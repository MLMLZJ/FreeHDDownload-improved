package cn.dousave.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import org.json.JSONObject;

/**
 * Offline checks for the Bilibili multi-part orchestration, driven by a fake transport.
 * This covers what the pure parser tests cannot: how many requests a resolve makes, which
 * part the playurl is fetched for, and what happens when the requested part does not exist.
 */
public final class OrchestrationTest {
    private static final String VIEW =
        "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"title\":\"Series\",\"desc\":\"d\",\"pic\":\"p\"," +
        "\"owner\":{\"name\":\"Owner\"},\"videos\":3,\"pages\":[" +
        "{\"page\":1,\"part\":\"One\",\"cid\":101,\"duration\":5}," +
        "{\"page\":2,\"part\":\"Two\",\"cid\":102,\"duration\":5}," +
        "{\"page\":3,\"part\":\"Three\",\"cid\":103,\"duration\":5}]}}";

    private static String play(long cid) {
        return "{\"code\":0,\"data\":{\"dash\":{\"video\":[{\"codecs\":\"avc1.640028\",\"width\":1920," +
            "\"height\":1080,\"base_url\":\"https://example.invalid/" + cid + ".m4s\"}]," +
            "\"audio\":[{\"mime_type\":\"audio/mp4\",\"bandwidth\":128000," +
            "\"base_url\":\"https://example.invalid/" + cid + "-a.m4s\"}]}}}";
    }

    public static void main(String[] arguments) throws Exception {
        FakeTransport fake = new FakeTransport();
        VideoResolver resolver = new VideoResolver("", fake);
        VideoInfo info = resolver.resolve("https://www.bilibili.com/video/BV1xx411c7mD");

        check(fake.playCalls == 0, "Resolving a multi-part link makes no playurl request");
        check(fake.viewCalls == 1, "Resolving fetches the view metadata once");
        check(info.variants.size() == 3, "Every part is listed without fetching its stream");
        check(info.variants.get(0).needsLoad() && info.variants.get(2).needsLoad(),
            "Parts start as lazy placeholders");
        check(info.variants.get(1).part.startsWith("P2") && info.variants.get(1).name.equals("Two"),
            "Placeholder carries the part title");
        check(info.biliBvid.equals("BV1xx411c7mD") && info.biliPages.size() == 3,
            "Metadata needed for later loading is retained");

        VideoInfo.Variant second = info.variants.get(1);
        VideoInfo loaded = VideoResolver.loadBiliPart(info, second, fake, "");
        check(fake.playCalls == 1, "Loading one part makes exactly one playurl request");
        check(fake.lastCid == 102, "Playurl is requested for the selected part's cid");
        check(loaded.variants.size() == 1 && loaded.variants.get(0).urls.get(0).contains("102"),
            "Loaded streams belong to the selected part");

        VideoInfo.Variant third = info.variants.get(2);
        VideoResolver.loadBiliPart(info, third, fake, "");
        check(fake.playCalls == 2 && fake.lastCid == 103, "Each part is fetched on demand");

        VideoInfo.Variant notAPart = new VideoInfo.Variant();
        boolean rejected = false;
        try {
            VideoResolver.loadBiliPart(info, notAPart, fake, "");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "A non-part variant is rejected before any request");
        check(fake.playCalls == 2, "Rejected load sends no request");

        // Out-of-range ?p= is still validated up front.
        FakeTransport bad = new FakeTransport();
        boolean outOfRange = false;
        try {
            new VideoResolver("", bad).resolve("https://www.bilibili.com/video/BV1xx411c7mD?p=9");
        } catch (Exception expected) {
            outOfRange = expected.getMessage().contains("超出范围");
        }
        check(outOfRange, "?p= beyond the page count is rejected");
        check(bad.playCalls == 0, "Rejected part number sends no playurl request");

        // A single-part link keeps the old eager behaviour and needs no placeholder logic.
        FakeTransport single = new FakeTransport();
        single.singlePart = true;
        VideoInfo one = new VideoResolver("", single).resolve("https://www.bilibili.com/video/BV1xx411c7mD");
        check(single.playCalls == 1, "Single-part links still resolve their stream during parse");
        check(!one.variants.get(0).needsLoad(), "Single-part result is immediately downloadable");

        System.out.println("Orchestration checks passed.");
    }

    private static final class FakeTransport implements VideoResolver.Transport {
        int viewCalls;
        int playCalls;
        long lastCid;
        boolean singlePart;

        @Override
        public HttpClient.Response request(String url, String method, String body, String referer,
                                           HashMap<String, String> headers) {
            HttpClient.Response response = new HttpClient.Response();
            response.code = 200;
            if (url.contains("/web-interface/view")) {
                viewCalls += 1;
                if (singlePart) {
                    response.body = VIEW.replace("\"videos\":3", "\"videos\":1")
                        .replace("{\"page\":2,\"part\":\"Two\",\"cid\":102,\"duration\":5},", "")
                        .replace("{\"page\":3,\"part\":\"Three\",\"cid\":103,\"duration\":5}", "");
                } else {
                    response.body = VIEW;
                }
            } else if (url.contains("/player/playurl")) {
                playCalls += 1;
                String cid = url.replaceAll(".*[?&]cid=(\\d+).*", "$1");
                lastCid = Long.parseLong(cid);
                response.body = play(lastCid);
            } else {
                response.body = "{\"code\":0,\"data\":{}}";
            }
            return response;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
