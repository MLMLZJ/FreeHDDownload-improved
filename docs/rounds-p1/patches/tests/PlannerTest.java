package cn.dousave.desktop;

import cn.dousave.app.VideoInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Offline checks for the download plan: which entries are chosen and how they are named.
 * Nothing here touches the network or the disk, which is exactly the gap P1 closes.
 */
public final class PlannerTest {
    public static void main(String[] arguments) throws Exception {
        selectionRules();
        galleryPlan();
        videoPlan();
        nameSafety();
        System.out.println("Planner checks passed.");
    }

    private static void selectionRules() {
        check(DownloadPlanner.selection(new int[0], 3).equals(Arrays.asList(0, 1, 2)),
            "Empty selection means everything");
        check(DownloadPlanner.selection(new int[] {2}, 3).equals(Arrays.asList(2)),
            "A single pick stays a single pick");
        check(DownloadPlanner.selection(new int[] {5, -1}, 3).equals(Arrays.asList(0, 1, 2)),
            "Out-of-range picks fall back to everything");
        check(DownloadPlanner.selection(new int[] {0, 9}, 3).equals(Arrays.asList(0)),
            "Valid picks survive alongside an out-of-range one");
    }

    private static void galleryPlan() {
        VideoInfo info = new VideoInfo();
        info.title = "Gallery";
        info.images.add(still(1));
        info.images.add(motion(2));
        info.images.add(still(3));

        List<DownloadPlanner.Item> all = DownloadPlanner.gallery(info, null);
        check(all.size() == 3, "Null selection plans every gallery entry");
        check(all.get(0).name.equals("Gallery_1"), "Still image name is 标题_序号");
        check(all.get(1).name.equals("Gallery_2_motion"), "Live photo name carries the _motion suffix");
        check(all.get(0).label.equals("第 1 项图片") && all.get(1).label.equals("第 2 项实况"),
            "Labels describe the entry kind");
        check(!all.get(0).needsLoad && !all.get(1).needsLoad, "Gallery entries never need a stream load");

        List<DownloadPlanner.Item> picked = DownloadPlanner.gallery(info, Arrays.asList(2));
        check(picked.size() == 1 && picked.get(0).index == 2 && picked.get(0).name.equals("Gallery_3"),
            "Explicit selection plans only the chosen entry");

        VideoInfo grouped = new VideoInfo();
        grouped.title = "Series";
        VideoInfo.GalleryEntry p1 = still(1);
        p1.group = "P1";
        VideoInfo.GalleryEntry p2 = motion(3);
        p2.group = "P2";
        grouped.images.add(p1);
        grouped.images.add(p2);
        List<DownloadPlanner.Item> parts = DownloadPlanner.gallery(grouped, null);
        check(parts.get(0).name.equals("Series_P1_1"), "Grouped name inserts the part");
        check(parts.get(1).name.equals("Series_P2_3_motion"), "Grouped live photo keeps part and suffix");
        check(parts.get(1).label.equals("P2 第 3 项实况"), "Grouped label leads with the part");
    }

    private static void videoPlan() {
        VideoInfo single = new VideoInfo();
        single.title = "Clip";
        single.variants.add(variant("", false));
        List<DownloadPlanner.Item> one = DownloadPlanner.videos(single, null);
        check(one.size() == 1 && one.get(0).name.equals("Clip"), "Single video has no part suffix");
        check(one.get(0).label.isEmpty(), "Single video has an empty label");

        VideoInfo multi = new VideoInfo();
        multi.title = "Series";
        multi.variants.add(variant("P1 · ", false));
        multi.variants.add(variant("P4 · ", true));
        List<DownloadPlanner.Item> parts = DownloadPlanner.videos(multi, Arrays.asList(1));
        check(parts.size() == 1 && parts.get(0).name.equals("Series_P4"), "Multi-part name is 标题_P4");
        check(parts.get(0).label.equals("P4"), "Part label drops the separator");
        check(parts.get(0).needsLoad, "A lazy part is flagged for loading before download");

        List<DownloadPlanner.Item> all = DownloadPlanner.videos(multi, null);
        check(all.size() == 2 && all.get(0).name.equals("Series_P1") && all.get(1).name.equals("Series_P4"),
            "Null selection plans every part");
    }

    private static void nameSafety() {
        check(DownloadPlanner.safeName("CON").equals("_CON"), "Reserved Windows name is prefixed");
        check(DownloadPlanner.safeName("a:b/c").equals("a_b_c"), "Illegal path characters are replaced");
        check(DownloadPlanner.safeName("   ").equals("download"), "Blank title falls back to download");
        check(DownloadPlanner.safeName("trailing...").equals("trailing"), "Trailing dots are stripped");
        check(DownloadPlanner.safeName(repeat("字", 100)).codePointCount(0,
            DownloadPlanner.safeName(repeat("字", 100)).length()) <= 60, "Long titles are truncated");
    }

    private static VideoInfo.GalleryEntry still(int position) {
        VideoInfo.GalleryEntry entry = new VideoInfo.GalleryEntry(new ArrayList<>(), false, position);
        entry.urls.add("https://example.invalid/" + position + ".jpg");
        return entry;
    }

    private static VideoInfo.GalleryEntry motion(int position) {
        VideoInfo.GalleryEntry entry = new VideoInfo.GalleryEntry(new ArrayList<>(), true, position);
        entry.urls.add("https://example.invalid/" + position + ".mp4");
        return entry;
    }

    private static VideoInfo.Variant variant(String part, boolean needsLoad) {
        VideoInfo.Variant variant = new VideoInfo.Variant();
        variant.part = part;
        variant.width = 1920;
        variant.height = 1080;
        if (needsLoad) {
            variant.biliPage = 4;
        } else {
            variant.urls.add("https://example.invalid/v.m4s");
        }
        return variant;
    }

    private static String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
