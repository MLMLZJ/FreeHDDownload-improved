package cn.dousave.app;

import java.util.Collections;
import org.json.JSONObject;

/** Offline checks for the platform split: dispatch, host matching and legacy delegation. */
public final class PlatformTest {
    public static void main(String[] arguments) throws Exception {
        PlatformTestPlatforms();

        // The legacy static entry points must still reach the platform implementations.
        JSONObject metadata = new JSONObject("{\"bvid\":\"BV1xx411c7mD\",\"title\":\"T\",\"videos\":1,\"owner\":{\"name\":\"O\"}}");
        JSONObject page = new JSONObject("{\"page\":1,\"part\":\"P\",\"duration\":5}");
        JSONObject play = new JSONObject("{\"dash\":{\"video\":[{\"codecs\":\"avc1\",\"width\":1920,\"height\":1080,"
            + "\"base_url\":\"https://example.invalid/v.m4s\"}],\"audio\":[{\"mime_type\":\"audio/mp4\","
            + "\"bandwidth\":128000,\"base_url\":\"https://example.invalid/a.m4s\"}]}}");
        check(VideoResolver.parseBili(metadata, page, play).variants.size() == 1,
            "parseBili delegates to the Bilibili platform");
        check(BilibiliPlatform.parseBili(metadata, page, play).variants.size() == 1,
            "The platform exposes parseBili directly");
        check(Platforms.forUrl("https://www.douyin.com/video/1").name().equals("抖音"), "URL host selects Douyin");
        check(Platforms.forUrl("https://b23.tv/x").name().equals("B站"), "URL host selects Bilibili");
        boolean rejected = false;
        try {
            Platforms.forUrl("https://example.invalid/x");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Unknown host is rejected by the registry");

        // Lookalike hosts must not be claimed by a platform.
        check(!new DouyinPlatform().matches("https://douyin.com.attacker.example/x"), "Douyin rejects lookalike host");
        check(!new BilibiliPlatform().matches("https://bilibili.com.attacker.example/x"), "Bilibili rejects lookalike host");
        check(!new XiaohongshuPlatform().matches("not a url"), "Malformed URL matches nothing");
        System.out.println("Platform checks passed.");
    }

    private static void PlatformTestPlatforms() throws Exception {
        // A custom registry proves dispatch uses the injected list, not a hard-coded chain.
        Platform stub = new Platform() {
            public String name() {
                return "Stub";
            }

            public boolean matches(String url) {
                return url.contains("stub.invalid");
            }

            public VideoInfo resolve(String url, ResolveContext context) {
                VideoInfo info = new VideoInfo();
                info.platform = "Stub";
                info.title = "stub";
                return info;
            }

            public PlatformProfile profile() {
                return PlatformProfile.Bilibili.current();
            }
        };
        VideoResolver resolver = new VideoResolver("", new HttpClientTransport(), Collections.singletonList(stub));
        check(resolver.resolve("https://stub.invalid/item/1").title.equals("stub"),
            "Dispatcher uses the injected platform list");
        boolean rejected = false;
        try {
            resolver.resolve("just some text without a link");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Input without a link is still rejected for a custom registry");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
