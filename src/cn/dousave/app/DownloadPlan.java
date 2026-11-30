package cn.dousave.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Selection and progress wording shared by the desktop and Android UIs.
 *
 * <p>Before this class each UI independently decided "what is selected" and formatted its own
 * status strings, so the same download read differently on the two platforms and the rules
 * drifted apart. Both UIs now derive selection from these helpers and format status through
 * {@link Wording}, keeping user-visible behavior identical.
 */
public final class DownloadPlan {
    private DownloadPlan() {}

    /** Selected indexes, or every index when nothing is selected ("不选则全部保存"). */
    public static List<Integer> selection(int[] selectedIndices, int size) {
        List<Integer> picks = new ArrayList<>();
        for (int index : selectedIndices) {
            if (index >= 0 && index < size) {
                picks.add(index);
            }
        }
        if (picks.isEmpty()) {
            for (int index = 0; index < size; index++) {
                picks.add(index);
            }
        }
        return picks;
    }

    /** Single item pick, clamped to a valid index so a UI with no selection still works. */
    public static List<Integer> single(int index, int size) {
        List<Integer> picks = new ArrayList<>();
        if (size > 0) {
            picks.add(index >= 0 && index < size ? index : 0);
        }
        return picks;
    }

    /** Offset shown in "X / total" progress, or -1 when there is only one item. */
    public static String counter(int position, int total) {
        return total > 1 ? (position + 1) + " / " + total : "";
    }

    /** Shared user-facing strings, so both platforms say the same thing. */
    public static final class Wording {
        private Wording() {}

        public static String downloadingGallery(int position, int total) {
            return "正在下载图集 " + (position + 1) + " / " + total;
        }

        public static String downloadingVideo(int position, int total) {
            return "正在下载视频" + suffix(counter(position, total));
        }

        public static String downloadingAudio(int position, int total) {
            return "正在下载音频" + suffix(counter(position, total));
        }

        public static String merging(int position, int total) {
            return "正在合并音视频" + suffix(counter(position, total));
        }

        public static String resolving(String label) {
            return "正在解析" + label + "…";
        }

        /** "已接收 1.2 MB · 45%"; {@code expected <= 0} omits the percentage. */
        public static String received(long bytes, long expected) {
            return String.format(Locale.ROOT, "已接收 %.1f MB", bytes / 1048576.0) + percent(bytes, expected);
        }

        /** Mobile variant of {@link #received} using "已下载" wording. */
        public static String downloaded(long bytes, long expected) {
            return String.format(Locale.CHINA, "已下载 %.1f MB", bytes / 1048576.0) + percent(bytes, expected);
        }

        /** "x / y MB" for the Android notification when the size is known. */
        public static String downloadedOfTotal(long bytes, long expected) {
            return String.format(Locale.CHINA, "%.1f / %.1f MB", bytes / 1048576.0, expected / 1048576.0);
        }

        public static String parsedType(VideoInfo info) {
            if (info.article) {
                return "文章";
            }
            return info.variants.isEmpty() ? "图文" : "视频";
        }

        private static String percent(long bytes, long expected) {
            return expected > 0 ? " · " + bytes * 100 / expected + "%" : "";
        }

        private static String suffix(String counter) {
            return counter.isEmpty() ? "" : " " + counter;
        }
    }
}
