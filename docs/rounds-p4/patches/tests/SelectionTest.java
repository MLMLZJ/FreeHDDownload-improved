package cn.dousave.desktop;

import cn.dousave.app.VideoInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Offline checks for selective saving. Source URLs are deliberately unroutable, so the point of
 * each check is how many numbered entries the downloader touches, not whether bytes arrive.
 */
public final class SelectionTest {
    public static void main(String[] arguments) throws Exception {
        List<Integer> all = DesktopApp.selection(new int[0], 5);
        check(all.equals(Arrays.asList(0, 1, 2, 3, 4)), "Nothing selected keeps the save-all behaviour");
        List<Integer> picked = DesktopApp.selection(new int[] {1, 3}, 5);
        check(picked.equals(Arrays.asList(1, 3)), "Selected rows are the only entries listed");
        List<Integer> outOfRange = DesktopApp.selection(new int[] {7, -1}, 5);
        check(outOfRange.equals(Arrays.asList(0, 1, 2, 3, 4)), "Out-of-range rows are ignored, then all is saved");

        Path directory = Paths.get(arguments[0], "selective");
        Files.createDirectories(directory);
        VideoInfo gallery = new VideoInfo();
        gallery.title = "Gallery";
        for (int index = 1; index <= 4; index++) {
            ArrayList<String> urls = new ArrayList<>();
            urls.add("https://example.invalid/image" + index + ".jpg");
            gallery.addStillImage(urls, index);
        }
        DesktopDownload.DownloadResult two = DesktopDownload.saveImages(gallery, Arrays.asList(1, 3), directory, text -> {});
        check(two.files.isEmpty(), "Unroutable sources download nothing");
        check(two.failures.size() == 2, "Only the two selected gallery entries are attempted");
        check(two.failures.get(0).startsWith("第 2 项图片：") && two.failures.get(1).startsWith("第 4 项图片："),
            "Attempted entries are the selected #2 and #4");
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            check(files.noneMatch(path -> path.getFileName().toString().endsWith(".part")),
                "Failed selections leave no temporary files");
        }

        VideoInfo videos = new VideoInfo();
        videos.title = "Series";
        for (int index = 1; index <= 3; index++) {
            VideoInfo.Variant variant = new VideoInfo.Variant();
            variant.part = "P" + index + " · ";
            variant.width = 1920;
            variant.height = 1080;
            ArrayList<String> urls = new ArrayList<>();
            urls.add("https://example.invalid/p" + index + ".m4s");
            variant.urls.addAll(urls);
            videos.variants.add(variant);
        }
        DesktopDownload.DownloadResult one = DesktopDownload.saveVideos(videos, Arrays.asList(2), directory, text -> {});
        check(one.files.isEmpty(), "Unroutable video download saves nothing");
        check(one.failures.size() == 1 && one.failures.get(0).startsWith("P3 视频："),
            "Only the selected P3 video is attempted");

        VideoInfo grouped = new VideoInfo();
        grouped.title = "Gallery";
        VideoInfo.GalleryEntry grouped1 = new VideoInfo.GalleryEntry(new ArrayList<>(), false, 1);
        grouped1.group = "P1";
        grouped1.urls.add("https://example.invalid/p1-1.jpg");
        VideoInfo.GalleryEntry grouped2 = new VideoInfo.GalleryEntry(new ArrayList<>(), false, 2);
        grouped2.group = "P2";
        grouped2.urls.add("https://example.invalid/p2-1.jpg");
        grouped.images.add(grouped1);
        grouped.images.add(grouped2);
        DesktopDownload.DownloadResult groupedResult = DesktopDownload.saveImages(grouped,
            Arrays.asList(1), directory, text -> {});
        check(groupedResult.failures.size() == 1 && groupedResult.failures.get(0).startsWith("P2 第 2 项图片："),
            "Grouped part name appears in the failure list");
        System.out.println("Selection checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
