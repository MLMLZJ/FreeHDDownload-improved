package cn.dousave.desktop;

import cn.dousave.app.DownloadPlan;
import cn.dousave.app.HttpClient;
import cn.dousave.app.ImageMedia;
import cn.dousave.app.MediaTransfer;
import cn.dousave.app.NetworkPolicy;
import cn.dousave.app.VideoInfo;
import cn.dousave.app.VideoResolver;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import org.mp4parser.Container;
import org.mp4parser.IsoFile;
import org.mp4parser.muxer.Movie;
import org.mp4parser.muxer.Track;
import org.mp4parser.muxer.builder.DefaultMp4Builder;
import org.mp4parser.muxer.container.mp4.MovieCreator;

public final class DesktopDownload {
    private DesktopDownload() {}

    /** Appends one JSON object per line to {@code <data>/downloads.jsonl}; best effort. */
    static volatile Path logFile;

    static void log(String event, String part, String detail) {
        Path file = logFile;
        if (file == null) {
            return;
        }
        try {
            org.json.JSONObject line = new org.json.JSONObject();
            line.put("t", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
                .format(new java.util.Date()));
            line.put("event", event);
            if (!part.isEmpty()) {
                line.put("part", part);
            }
            if (detail != null && !detail.isEmpty()) {
                line.put("detail", detail);
            }
            Files.createDirectories(file.getParent());
            Files.write(file, (line.toString() + System.lineSeparator()).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // Logging must never break a download.
        }
    }

    public static List<Path> save(VideoInfo info, int selected, boolean images, Path directory,
                                  Consumer<String> status) throws Exception {
        return saveDetailed(info, selected, images, directory, status).files;
    }

    public static DownloadResult saveVideos(VideoInfo info, List<Integer> selected, Path directory,
                                            Consumer<String> status) throws Exception {
        return saveDetailed(info, selected, false, null, directory, status);
    }

    public static DownloadResult saveImages(VideoInfo info, List<Integer> images, Path directory,
                                            Consumer<String> status) throws Exception {
        return saveDetailed(info, null, true, images, directory, status);
    }

    public static final class DownloadResult {
        public final List<Path> files;
        public final int silentMotionCount;
        public final List<String> failures;
        /** How many failures were transient and are worth another attempt. */
        public int retryableFailures;

        private DownloadResult(List<Path> files, int silentMotionCount, List<String> failures) {
            this.files = files;
            this.silentMotionCount = silentMotionCount;
            this.failures = failures;
        }
    }

    public static DownloadResult saveDetailed(VideoInfo info, int selected, boolean images, Path directory,
                                              Consumer<String> status) throws Exception {
        if (images) {
            return saveDetailed(info, null, true, null, directory, status);
        }
        return saveDetailed(info, java.util.Collections.singletonList(selected), false, null, directory, status);
    }

    /**
     * Downloads the listed variant indexes or gallery indexes. A null selection keeps the
     * original "everything" behavior, so Android and existing callers are unaffected.
     */
    public static DownloadResult saveDetailed(VideoInfo info, List<Integer> selected, boolean images,
                                              List<Integer> gallery, Path directory,
                                              Consumer<String> status) throws Exception {
        prepareDestination(directory);
        List<Path> completed = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int silentMotionCount = 0;
        int retryableFailures = 0;
        if (images) {
            List<DownloadPlanner.Item> items = DownloadPlanner.gallery(info, gallery);
            int total = items.size();
            for (int position = 0; position < total; position++) {
                checkCancelled();
                DownloadPlanner.Item item = items.get(position);
                VideoInfo.GalleryEntry entry = info.images.get(item.index);
                status.accept(DownloadPlan.Wording.downloadingGallery(position, total));
                Path partial = null;
                try {
                    partial = Files.createTempFile(directory, ".fhd-gallery-", ".part");
                    String extension = transfer(entry.urls, info.referer, partial, status, entry);
                    boolean silent = entry.motion && !hasAudioTrack(partial);
                    Path target = uniquePath(directory, item.name, extension);
                    checkCancelled();
                    Files.move(partial, target);
                    completed.add(target);
                    log("saved", entry.group, target.getFileName() + " " + Files.size(target) + " bytes");
                    if (silent) {
                        silentMotionCount += 1;
                    }
                } catch (CancellationException error) {
                    throw error;
                } catch (Exception error) {
                    failures.add(item.label + "：" + error.getMessage());
                    log(retryable(error) ? "failed-transient" : "failed-permanent", entry.group,
                        item.label + "：" + error.getMessage());
                    if (retryable(error)) {
                        retryableFailures += 1;
                    }
                } finally {
                    if (partial != null) {
                        Files.deleteIfExists(partial);
                    }
                }
            }
            return result(completed, silentMotionCount, failures, retryableFailures);
        }
        List<DownloadPlanner.Item> items = DownloadPlanner.videos(info, selected);
        int total = items.size();
        for (int position = 0; position < total; position++) {
            checkCancelled();
            DownloadPlanner.Item item = items.get(position);
            VideoInfo.Variant variant = info.variants.get(item.index);
            String label = item.label;
            String prefix = label.isEmpty() ? "" : label + " ";
            status.accept(DownloadPlan.Wording.downloadingVideo(position, total));
            Path video = Files.createTempFile(directory, ".fhd-video-", ".part");
            Path audio = null;
            Path merged = null;
            try {
                if (item.needsLoad) {
                    status.accept(DownloadPlan.Wording.resolving(label));
                    VideoInfo part = new VideoResolver(info.biliCookie).loadBiliPart(info, variant);
                    if (part.variants.isEmpty()) {
                        throw new Exception("该分P没有可保存的视频流");
                    }
                    VideoInfo.Variant loaded = part.variants.get(0);
                    variant.urls.addAll(loaded.urls);
                    variant.audioUrls.addAll(loaded.audioUrls);
                }
                transfer(variant.urls, info.referer, video, status);
                Path finished = video;
                if (!variant.audioUrls.isEmpty()) {
                    audio = Files.createTempFile(directory, ".fhd-audio-", ".part");
                    merged = Files.createTempFile(directory, ".fhd-merge-", ".part");
                    status.accept(DownloadPlan.Wording.downloadingAudio(position, total));
                    transfer(variant.audioUrls, info.referer, audio, status);
                    checkCancelled();
                    status.accept(DownloadPlan.Wording.merging(position, total));
                    mux(video, audio, merged);
                    finished = merged;
                }
                verifyMp4(finished);
                checkCancelled();
                Path target = uniquePath(directory, item.name, ".mp4");
                Files.move(finished, target);
                completed.add(target);
                log("saved", label, target.getFileName() + " " + Files.size(target) + " bytes");
            } catch (CancellationException error) {
                log("cancelled", label, null);
                throw error;
            } catch (Exception error) {
                failures.add(prefix + "视频：" + error.getMessage());
                log(retryable(error) ? "failed-transient" : "failed-permanent", label, error.getMessage());
                if (retryable(error)) {
                    retryableFailures += 1;
                }
            } finally {
                Files.deleteIfExists(video);
                if (audio != null) {
                    Files.deleteIfExists(audio);
                }
                if (merged != null) {
                    Files.deleteIfExists(merged);
                }
            }
        }
        return result(completed, 0, failures, retryableFailures);
    }

    private static DownloadResult result(List<Path> files, int silentMotionCount, List<String> failures,
                                         int retryableFailures) {
        DownloadResult result = new DownloadResult(files, silentMotionCount, failures);
        result.retryableFailures = retryableFailures;
        return result;
    }

    /** True when the failure came from a transient transfer condition. */
    static boolean retryable(Exception error) {
        return error instanceof MediaTransfer.TransferException
            && ((MediaTransfer.TransferException) error).retryable();
    }

    private static void prepareDestination(Path directory) throws IOException {
        try {
            Files.createDirectories(directory);
            Path probe = Files.createTempFile(directory, ".fhd-write-check-", ".part");
            try {
                Files.write(probe, new byte[] {0}, StandardOpenOption.WRITE);
            } finally {
                Files.deleteIfExists(probe);
            }
        } catch (AccessDeniedException | SecurityException denied) {
            throw new IOException("应用无法写入所选目录 " + directory + "。请点击“选择目录”，换一个可写的文件夹。", denied);
        } catch (IOException error) {
            throw new IOException("无法使用所选目录 " + directory + "。请点击“选择目录”后重试。"
                + "（" + error.getMessage() + "）", error);
        }
    }

    private static void transfer(List<String> sources, String referer, Path destination,
                                 Consumer<String> status) throws Exception {
        transfer(sources, referer, destination, status, null);
    }

    private static String transfer(List<String> sources, String referer, Path destination,
                                   Consumer<String> status, VideoInfo.GalleryEntry entry) throws Exception {
        boolean motion = entry != null && entry.motion;
        try {
            MediaTransfer.fetch(sources, referer, new PathTarget(destination), new StatusListener(status),
                url -> {
                    NetworkPolicy.check(url, true);
                    if (motion && !VideoInfo.isUnmarkedUrl(url.toString())) {
                        throw new Exception("平台返回了带水印的实况地址");
                    }
                });
        } catch (MediaTransfer.TransferException error) {
            if (error.kind == MediaTransfer.Kind.CANCELLED) {
                throw new CancellationException("已取消");
            }
            throw error;
        }
        if (entry == null) {
            return "";
        }
        if (entry.motion) {
            verifyMp4(destination);
            return ".mp4";
        }
        return imageExtension(destination);
    }

    /** Resumes into the same partial file across retries. */
    private static final class PathTarget implements MediaTransfer.Target {
        private final Path file;

        PathTarget(Path file) {
            this.file = file;
        }

        @Override
        public long existing() throws IOException {
            return Files.exists(file) ? Files.size(file) : 0;
        }

        @Override
        public OutputStream open(long skipTo) throws IOException {
            if (skipTo <= 0) {
                return Files.newOutputStream(file, StandardOpenOption.TRUNCATE_EXISTING);
            }
            return Files.newOutputStream(file, StandardOpenOption.APPEND);
        }
    }

    /** Throttles progress callbacks the same way the original loop did. */
    private static final class StatusListener implements MediaTransfer.Listener {
        private final Consumer<String> status;
        private long lastUpdate;

        StatusListener(Consumer<String> status) {
            this.status = status;
        }

        @Override
        public boolean cancelled() {
            return Thread.currentThread().isInterrupted();
        }

        @Override
        public void progress(long received, long expected) {
            if (System.currentTimeMillis() - lastUpdate <= 250) {
                return;
            }
            String message = DownloadPlan.Wording.received(received, expected);
            status.accept(message);
            lastUpdate = System.currentTimeMillis();
        }

        @Override
        public void retry(int attempt, int attempts, long delayMillis, MediaTransfer.TransferException error) {
            String reason = error.kind == MediaTransfer.Kind.INCOMPLETE ? "文件不完整" : error.getMessage();
            status.accept("网络波动，" + (delayMillis / 1000.0) + " 秒后重试（" + attempt + "/" + attempts + "）：" + reason);
        }
    }

    public static void mux(Path video, Path audio, Path destination) throws Exception {
        Path temporaryRoot = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(temporaryRoot);
        java.util.Set<Path> existing = new java.util.HashSet<>();
        try (java.util.stream.Stream<Path> files = Files.list(temporaryRoot)) {
            files.filter(path -> path.getFileName().toString().startsWith("MediaDataBox")).forEach(existing::add);
        }
        try {
            try (FileChannel videoChannel = FileChannel.open(video); FileChannel audioChannel = FileChannel.open(audio);
                 HeapSource videoSource = new HeapSource(video); HeapSource audioSource = new HeapSource(audio)) {
                Movie videoMovie = MovieCreator.build(videoChannel, videoSource, video.toString());
                Movie audioMovie = MovieCreator.build(audioChannel, audioSource, audio.toString());
                writeMovie(videoMovie, audioMovie, destination);
            }
        } finally {
            try (java.util.stream.Stream<Path> files = Files.list(temporaryRoot)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    if (file.getFileName().toString().startsWith("MediaDataBox") && !existing.contains(file)) {
                        Files.deleteIfExists(file);
                    }
                }
            }
        }
    }

    private static void writeMovie(Movie videoMovie, Movie audioMovie, Path destination) throws Exception {
        List<Track> opened = new ArrayList<>();
        opened.addAll(videoMovie.getTracks());
        opened.addAll(audioMovie.getTracks());
        try {
            Movie output = new Movie();
            boolean hasVideo = false;
            boolean hasAudio = false;
            for (Track track : videoMovie.getTracks()) {
                if (track.getHandler().equals("vide")) {
                    output.addTrack(track);
                    hasVideo = true;
                }
            }
            for (Track track : audioMovie.getTracks()) {
                if (track.getHandler().equals("soun")) {
                    output.addTrack(track);
                    hasAudio = true;
                }
            }
            if (!hasVideo || !hasAudio) {
                throw new Exception("缺少完整的视频或音频轨道");
            }
            checkCancelled();
            Container container = new DefaultMp4Builder().build(output);
            try (FileChannel channel = FileChannel.open(destination, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                container.writeContainer(channel);
            }
            checkCancelled();
        } finally {
            for (Track track : opened) {
                track.close();
            }
        }
    }

    private static final class HeapSource implements org.mp4parser.muxer.RandomAccessSource {
        private final FileChannel channel;

        HeapSource(Path file) throws Exception {
            channel = FileChannel.open(file);
        }

        @Override
        public java.nio.ByteBuffer get(long offset, long size) throws java.io.IOException {
            if (size > Integer.MAX_VALUE) {
                throw new java.io.IOException("单次读取的数据过大");
            }
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate((int) size);
            long position = offset;
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer, position);
                if (read < 0) {
                    throw new java.io.IOException("视频轨道不完整");
                }
                position += read;
            }
            buffer.flip();
            return buffer;
        }

        @Override
        public void close() throws java.io.IOException {
            channel.close();
        }
    }

    private static void verifyMp4(Path file) throws Exception {
        byte[] header = new byte[12];
        try (InputStream input = Files.newInputStream(file)) {
            if (input.read(header) < 12 || header[4] != 'f' || header[5] != 't' || header[6] != 'y' || header[7] != 'p') {
                throw new Exception("服务器没有返回 MP4 视频，未保存为成片");
            }
        }
    }

    static boolean hasAudioTrack(Path file) throws Exception {
        boolean hasVideo = false;
        boolean hasAudio = false;
        try (IsoFile movie = new IsoFile(file.toFile())) {
            if (movie.getMovieBox() == null) {
                throw new Exception("实况文件缺少 MP4 媒体信息，未保存");
            }
            for (org.mp4parser.boxes.iso14496.part12.TrackBox track : movie.getMovieBox()
                .getBoxes(org.mp4parser.boxes.iso14496.part12.TrackBox.class)) {
                org.mp4parser.boxes.iso14496.part12.MediaBox media = track.getMediaBox();
                if (media == null || media.getHandlerBox() == null || track.getSampleTableBox() == null
                    || track.getSampleTableBox().getSampleSizeBox() == null) {
                    continue;
                }
                String handler = media.getHandlerBox().getHandlerType();
                long sampleCount = track.getSampleTableBox().getSampleSizeBox().getSampleCount();
                if ("vide".equals(handler) && sampleCount > 0) {
                    hasVideo = true;
                }
                if ("soun".equals(handler) && sampleCount > 0) {
                    hasAudio = true;
                }
            }
        }
        if (!hasVideo) {
            throw new Exception("实况文件缺少有效视频轨，未保存");
        }
        return hasAudio;
    }

    static String imageExtension(Path file) throws Exception {
        try (InputStream input = Files.newInputStream(file)) {
            return ImageMedia.detect(input).extension;
        }
    }

    public static String safeName(String title) {
        return DownloadPlanner.safeName(title);
    }

    public static Path uniquePath(Path directory, String base, String extension) {
        Path target = directory.resolve(base + extension);
        int suffix = 2;
        while (Files.exists(target)) {
            target = directory.resolve(base + " (" + suffix + ")" + extension);
            suffix += 1;
        }
        return target;
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("已取消");
        }
    }
}
