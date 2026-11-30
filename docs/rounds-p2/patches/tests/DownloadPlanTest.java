package cn.dousave.app;

/** Offline checks for the selection and wording rules shared by both UIs (P2). */
public final class DownloadPlanTest {
    public static void main(String[] arguments) throws Exception {
        check(DownloadPlan.selection(new int[0], 3).equals(java.util.Arrays.asList(0, 1, 2)),
            "Empty selection means everything");
        check(DownloadPlan.selection(new int[] {2}, 3).equals(java.util.Arrays.asList(2)),
            "Single pick stays single");
        check(DownloadPlan.selection(new int[] {9, -1}, 3).equals(java.util.Arrays.asList(0, 1, 2)),
            "Out-of-range picks fall back to everything");
        check(DownloadPlan.single(7, 3).equals(java.util.Arrays.asList(0)), "Single clamps a bad index to 0");
        check(DownloadPlan.single(1, 0).isEmpty(), "Single into an empty list selects nothing");

        check(DownloadPlan.Wording.downloadingGallery(0, 3).equals("正在下载图集 1 / 3"),
            "Gallery progress wording");
        check(DownloadPlan.Wording.downloadingVideo(0, 1).equals("正在下载视频"),
            "Single video has no counter");
        check(DownloadPlan.Wording.downloadingVideo(1, 3).equals("正在下载视频 2 / 3"),
            "Multi video shows the counter");
        check(DownloadPlan.Wording.merging(0, 1).equals("正在合并音视频"), "Merge wording without counter");
        check(DownloadPlan.Wording.resolving("P4").equals("正在解析P4…"), "Part resolve wording");
        check(DownloadPlan.Wording.received(1048576, 2097152).equals("已接收 1.0 MB · 50%"),
            "Received wording includes percent");
        check(DownloadPlan.Wording.received(1048576, -1).equals("已接收 1.0 MB"),
            "Received wording omits percent when unknown");
        check(DownloadPlan.Wording.downloaded(1048576, -1).equals("已下载 1.0 MB"),
            "Android wording uses 已下载");
        check(DownloadPlan.Wording.downloadedOfTotal(1048576, 2097152).equals("1.0 / 2.0 MB"),
            "Android total wording");

        VideoInfo video = new VideoInfo();
        video.variants.add(new VideoInfo.Variant());
        check(DownloadPlan.Wording.parsedType(video).equals("视频"), "Type is video when streams exist");
        VideoInfo gallery = new VideoInfo();
        gallery.images.add(new VideoInfo.GalleryEntry(new java.util.ArrayList<>(), false, 1));
        check(DownloadPlan.Wording.parsedType(gallery).equals("图文"), "Type is gallery when only images");
        VideoInfo article = new VideoInfo();
        article.article = true;
        check(DownloadPlan.Wording.parsedType(article).equals("文章"), "Type is article");
        System.out.println("DownloadPlan checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
