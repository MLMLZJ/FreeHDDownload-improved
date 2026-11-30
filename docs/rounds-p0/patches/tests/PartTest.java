package cn.dousave.app;

import java.util.ArrayList;
import org.json.JSONObject;

/** Offline checks for the multi-part Bilibili merge introduced for selective downloads. */
public final class PartTest {
    public static void main(String[] arguments) throws Exception {
        // P2 is the part named in the link, so it is parsed once and must not be duplicated.
        String metadata = "{\"bvid\":\"BV1xx411c7mD\",\"title\":\"Series\",\"videos\":3," +
            "\"owner\":{\"name\":\"Owner\"},\"pages\":[{}, {}, {}]}";
        JSONObject page2 = new JSONObject("{\"page\":2,\"part\":\"Second\",\"cid\":222,\"duration\":5}");
        JSONObject play = new JSONObject("{\"dash\":{\"video\":[" +
            "{\"codecs\":\"avc1.640028\",\"width\":1920,\"height\":1080,\"base_url\":\"https://example.invalid/p2-1080.m4s\"}," +
            "{\"codecs\":\"avc1.4d401f\",\"width\":1280,\"height\":720,\"base_url\":\"https://example.invalid/p2-720.m4s\"}]," +
            "\"audio\":[{\"mime_type\":\"audio/mp4\",\"bandwidth\":128000,\"base_url\":\"https://example.invalid/p2.m4s\"}]}}");
        VideoInfo info = VideoResolver.parseBili(new JSONObject(metadata), page2, play);
        VideoResolver.applyBiliParts(info, 2, true);
        check(info.variants.size() == 2, "Selected part keeps both qualities");
        check(info.variants.get(0).part.equals("P2 · "), "Selected part labelled P2");
        check(info.variants.get(0).description.equals("Series · Second"), "Part title is kept for the status line");
        check(info.variants.get(0).label().startsWith("P2 · 1080P"), "Label combines part and quality");

        // Simulate the other parts that bilibili() appends after the selected one.
        VideoInfo.Variant p3 = new VideoInfo.Variant();
        p3.width = 3840;
        p3.height = 2160;
        p3.part = "P3 · ";
        p3.urls.add("https://example.invalid/p3-4k.m4s");
        p3.audioUrls.add("https://example.invalid/p3.m4s");
        VideoInfo.Variant p1 = new VideoInfo.Variant();
        p1.width = 640;
        p1.height = 360;
        p1.part = "P1 · ";
        p1.urls.add("https://example.invalid/p1.m4s");
        info.variants.add(p3);
        info.variants.add(p1);
        VideoResolver.applyBiliParts(info, 2, true);
        check(info.variants.size() == 4, "Merged variants keep every part");
        check(info.variants.get(0).part.equals("P1 · "), "P1 sorts before P2");
        check(info.variants.get(1).part.equals("P2 · ") && info.variants.get(2).part.equals("P2 · "),
            "P2 qualities stay together");
        check(info.variants.get(3).part.equals("P3 · "), "P3 comes last even at 4K");
        check(info.variants.get(1).label().startsWith("P2 · 1080P")
            && info.variants.get(2).label().startsWith("P2 · 720P"), "Quality order inside a part is kept");

        ArrayList<String> still = new ArrayList<>();
        still.add("https://example.invalid/cover.jpg");
        info.addStillImage(still, 1);
        VideoInfo.GalleryEntry motion = new VideoInfo.GalleryEntry(new ArrayList<>(), true, 2);
        info.images.add(motion);
        info.markGroup("P3");
        check(info.images.get(0).group.equals("P3") && info.images.get(1).group.equals("P3"),
            "Gallery entries of a part are grouped");
        check(info.images.get(0).label().equals("P3 · #1 图片"), "Gallery label keeps group and position");
        check(info.images.get(1).label().equals("P3 · #2 实况视频"), "Live photo label keeps group and position");

        VideoInfo single = new VideoInfo();
        single.variants.add(p1);
        VideoResolver.applyBiliParts(single, 1, false);
        check(single.variants.get(0).part.equals("P1 · "), "Single-part link keeps the existing label behaviour");
        check(single.variants.get(0).description.isEmpty(), "Single-part link needs no extra title");
        System.out.println("Part checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
