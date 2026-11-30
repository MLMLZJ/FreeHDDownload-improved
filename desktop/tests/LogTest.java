package cn.dousave.desktop;

import cn.dousave.app.VideoInfo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;

/** Offline checks for the JSONL download log written by DesktopDownload. */
public final class LogTest {
    public static void main(String[] arguments) throws Exception {
        Path directory = Paths.get(arguments[0], "logs");
        Files.createDirectories(directory);
        Path log = directory.resolve("downloads.jsonl");
        Files.deleteIfExists(log);
        DesktopDownload.logFile = log;

        VideoInfo info = new VideoInfo();
        info.title = "LogTest";
        VideoInfo.GalleryEntry first = new VideoInfo.GalleryEntry(new ArrayList<>(), false, 1);
        first.urls.add("https://example.invalid/one.jpg");
        VideoInfo.GalleryEntry second = new VideoInfo.GalleryEntry(new ArrayList<>(), false, 2);
        second.urls.add("https://example.invalid/two.jpg");
        info.images.add(first);
        info.images.add(second);

        DesktopDownload.DownloadResult result = DesktopDownload.saveImages(info, Arrays.asList(0, 1), directory, text -> {});
        check(result.failures.size() == 2, "Both unroutable images fail");
        check(Files.exists(log), "Log file is created when a download is attempted");
        String body = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        check(body.contains("\"event\":\"failed-permanent\""), "Permanent failure is recorded");
        check(body.lines().count() == 2, "One line per attempted entry");

        DesktopDownload.log("saved", "P4", "file.mp4 1234 bytes");
        String after = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        check(after.contains("\"event\":\"saved\"") && after.contains("\"part\":\"P4\""),
            "Direct log entries carry event and part");

        DesktopDownload.logFile = null;
        DesktopDownload.log("saved", "ignored", null);
        check(Files.size(log) == after.getBytes(StandardCharsets.UTF_8).length,
            "Logging is skipped when no log file is configured");
        System.out.println("Log checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
