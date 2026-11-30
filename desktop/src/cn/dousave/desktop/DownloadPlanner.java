package cn.dousave.desktop;

import cn.dousave.app.VideoInfo;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides which entries to download and how each one is named, without touching the disk or
 * the network. Splitting this out makes the selection and naming rules testable on their own
 * (see {@code PlannerTest}) and keeps {@link DesktopDownload} focused on executing transfers.
 */
final class DownloadPlanner {
    private DownloadPlanner() {}

    /** One item to download. {@code index} points into the gallery or variant list. */
    static final class Item {
        final int index;
        /** Display label for status lines, e.g. "P4" or "第 2 项实况". */
        final String label;
        /** File name stem before the extension. */
        final String name;
        /** True when the variant still needs its playurl before it can be downloaded. */
        final boolean needsLoad;
        final boolean motion;

        Item(int index, String label, String name, boolean needsLoad, boolean motion) {
            this.index = index;
            this.label = label;
            this.name = name;
            this.needsLoad = needsLoad;
            this.motion = motion;
        }
    }

    /** Selected indexes, or every index when nothing is selected ("不选则全部保存"). */
    static List<Integer> selection(int[] selectedIndices, int size) {
        return cn.dousave.app.DownloadPlan.selection(selectedIndices, size);
    }

    /** Full gallery plan; names match the historical "标题_序号[_motion]" scheme. */
    static List<Item> gallery(VideoInfo info, List<Integer> indexes) {
        String base = safeName(info.title);
        List<Integer> picks = indexes == null ? selection(new int[0], info.images.size()) : indexes;
        List<Item> items = new ArrayList<>();
        for (int index : picks) {
            VideoInfo.GalleryEntry entry = info.images.get(index);
            String label = "第 " + entry.position + " 项" + (entry.motion ? "实况" : "图片");
            if (!entry.group.isEmpty()) {
                label = entry.group + " " + label;
            }
            String name = base + "_" + entry.position + (entry.motion ? "_motion" : "");
            if (!entry.group.isEmpty()) {
                name = base + "_" + entry.group + "_" + entry.position + (entry.motion ? "_motion" : "");
            }
            items.add(new Item(index, label, name, false, entry.motion));
        }
        return items;
    }

    /** Full video plan; multi-part names become "标题_P4". */
    static List<Item> videos(VideoInfo info, List<Integer> indexes) {
        String base = safeName(info.title);
        List<Integer> picks = indexes == null ? selection(new int[0], info.variants.size()) : indexes;
        List<Item> items = new ArrayList<>();
        for (int index : picks) {
            VideoInfo.Variant variant = info.variants.get(index);
            String part = variant.part.replace(" · ", "");
            String label = part;
            String name = base + (part.isEmpty() ? "" : "_" + part);
            items.add(new Item(index, label, name, variant.needsLoad(), false));
        }
        return items;
    }

    /** Windows-safe file stem: reserved names, trailing dots and illegal characters removed. */
    static String safeName(String title) {
        String name = title.replaceAll("[\\x00-\\x1f<>:\"/\\\\|?*]", "_").replaceAll("[. ]+$", "").trim();
        if (name.isEmpty()) {
            name = "download";
        }
        if (name.length() > 75) {
            name = name.substring(0, name.offsetByCodePoints(0, Math.min(60, name.codePointCount(0, name.length()))));
        }
        if (name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")) {
            name = "_" + name;
        }
        return name;
    }
}
