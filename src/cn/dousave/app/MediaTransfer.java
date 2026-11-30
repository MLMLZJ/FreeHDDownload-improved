package cn.dousave.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * Streaming media transfer shared by the desktop and Android downloaders.
 *
 * <p>Retries transient failures with exponential backoff, resumes from the bytes already written
 * with a Range request, fails over across mirror URLs, and reports every failure as a typed
 * {@link TransferException} so the UI layer can decide between retrying and explaining.
 *
 * <p>The network policy, the write target and the progress sink are injected, which keeps the
 * retry/resume logic testable without touching the real CDN whitelist.
 */
public final class MediaTransfer {
    private MediaTransfer() {}

    public enum Kind { CANCELLED, NETWORK, HTTP, INCOMPLETE }

    /** Failure carrying a machine-readable kind instead of only a user-facing sentence. */
    public static final class TransferException extends Exception {
        public final Kind kind;
        public final int status;

        public TransferException(Kind kind, String message) {
            this(kind, message, 0, null);
        }

        public TransferException(Kind kind, String message, int status, Throwable cause) {
            super(message, cause);
            this.kind = kind;
            this.status = status;
        }

        /** Transient failures are worth another attempt; protocol answers are not. */
        public boolean retryable() {
            if (kind == Kind.NETWORK || kind == Kind.INCOMPLETE) {
                return true;
            }
            if (kind == Kind.HTTP) {
                return status == 408 || status == 425 || status == 429 || status >= 500;
            }
            return false;
        }
    }

    /** Receives the bytes. {@link #existing()} enables Range requests; {@link #open(long)} 0 truncates. */
    public interface Target {
        long existing() throws IOException;

        OutputStream open(long skipTo) throws IOException;
    }

    public interface Listener {
        boolean cancelled();

        void progress(long received, long expected);

        /** Called before backing off; the default keeps existing listeners silent. */
        default void retry(int attempt, int attempts, long delayMillis, TransferException error) {
        }
    }

    /** Extra per-hop validation, for example the Live Photo watermark rule. */
    public interface UrlCheck {
        void check(URL url) throws Exception;
    }

    public static final int DEFAULT_ATTEMPTS = 3;
    private static final int MAX_REDIRECTS = 8;
    private static final long BASE_DELAY = 700;
    private static final int BUFFER = 65536;

    public static final Listener SILENT = new Listener() {
        @Override
        public boolean cancelled() {
            return Thread.currentThread().isInterrupted();
        }

        @Override
        public void progress(long received, long expected) {
        }
    };

    private static final UrlCheck MEDIA_POLICY = new UrlCheck() {
        @Override
        public void check(URL url) throws Exception {
            NetworkPolicy.check(url, true);
        }
    };

    public static void fetch(List<String> sources, String referer, Target target, Listener listener)
        throws TransferException {
        fetch(sources, referer, target, listener, MEDIA_POLICY);
    }

    public static void fetch(List<String> sources, String referer, Target target, Listener listener,
                             UrlCheck check) throws TransferException {
        TransferException failure = new TransferException(Kind.INCOMPLETE, "没有可用的下载地址");
        if (sources == null || sources.isEmpty()) {
            throw failure;
        }
        for (String source : sources) {
            if (listener.cancelled()) {
                throw cancelled();
            }
            try {
                fetchSource(source, referer, target, listener, check);
                return;
            } catch (TransferException error) {
                if (error.kind == Kind.CANCELLED) {
                    throw error;
                }
                failure = error;
            }
        }
        throw failure;
    }

    private static void fetchSource(String source, String referer, Target target, Listener listener,
                                    UrlCheck check) throws TransferException {
        for (int attempt = 0; attempt < DEFAULT_ATTEMPTS; attempt++) {
            if (listener.cancelled()) {
                throw cancelled();
            }
            try {
                attemptOnce(source, referer, target, listener, check);
                return;
            } catch (TransferException error) {
                if (error.kind == Kind.CANCELLED || !error.retryable() || attempt + 1 >= DEFAULT_ATTEMPTS) {
                    throw error;
                }
                long delay = BASE_DELAY << attempt;
                listener.retry(attempt + 1, DEFAULT_ATTEMPTS, delay, error);
                pause(delay, listener);
            }
        }
    }

    private static void attemptOnce(String source, String referer, Target target, Listener listener,
                                    UrlCheck check) throws TransferException {
        URL next;
        try {
            next = new URL(source);
        } catch (Exception error) {
            throw new TransferException(Kind.NETWORK, "下载地址无效", 0, error);
        }
        long existing;
        try {
            existing = Math.max(0, target.existing());
        } catch (IOException error) {
            throw new TransferException(Kind.INCOMPLETE, "无法读取临时文件", 0, error);
        }
        for (int redirect = 0; redirect < MAX_REDIRECTS; redirect++) {
            if (listener.cancelled()) {
                throw cancelled();
            }
            try {
                check.check(next);
            } catch (TransferException error) {
                throw error;
            } catch (Exception error) {
                throw new TransferException(Kind.HTTP, error.getMessage(), 0, error);
            }
            HttpURLConnection connection;
            try {
                connection = (HttpURLConnection) next.openConnection();
            } catch (IOException error) {
                throw new TransferException(Kind.NETWORK, "无法连接下载服务器", 0, error);
            }
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(15000);
                connection.setRequestProperty("User-Agent", HttpClient.AGENT);
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (!referer.isEmpty()) {
                    connection.setRequestProperty("Referer", referer);
                }
                if (existing > 0) {
                    connection.setRequestProperty("Range", "bytes=" + existing + "-");
                }
                int code;
                try {
                    code = connection.getResponseCode();
                } catch (IOException error) {
                    throw new TransferException(Kind.NETWORK, "网络连接中断", 0, error);
                }
                if (code >= 300 && code < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) {
                        throw new TransferException(Kind.HTTP, "下载地址跳转无效", code, null);
                    }
                    try {
                        next = new URL(next, location);
                    } catch (Exception error) {
                        throw new TransferException(Kind.HTTP, "下载地址跳转无效", code, error);
                    }
                    continue;
                }
                if (code == 416 && existing > 0) {
                    // The remote copy shrank or the range is stale; start over on the next hop.
                    existing = 0;
                    continue;
                }
                if (code != 200 && code != 206) {
                    throw new TransferException(Kind.HTTP, "下载服务器返回 HTTP " + code, code, null);
                }
                long skipTo = code == 206 ? existing : 0;
                long length = connection.getContentLengthLong();
                long expected = length > 0 ? skipTo + length : -1;
                receive(connection, target, skipTo, expected, listener);
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new TransferException(Kind.HTTP, "下载地址跳转次数过多", 0, null);
    }

    private static void receive(HttpURLConnection connection, Target target, long skipTo, long expected,
                                Listener listener) throws TransferException {
        long received = skipTo;
        try (InputStream input = connection.getInputStream();
             OutputStream output = target.open(skipTo)) {
            byte[] buffer = new byte[BUFFER];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (listener.cancelled()) {
                    throw cancelled();
                }
                output.write(buffer, 0, count);
                received += count;
                listener.progress(received, expected);
            }
        } catch (TransferException error) {
            throw error;
        } catch (IOException error) {
            // Whatever reached the disk stays there; the next attempt resumes from it.
            throw new TransferException(Kind.NETWORK, "下载中断：" + error.getMessage(), 0, error);
        }
        if (received <= 0) {
            throw new TransferException(Kind.INCOMPLETE, "下载文件不完整", 0, null);
        }
        if (expected > 0 && received != expected) {
            throw new TransferException(Kind.INCOMPLETE, "下载文件不完整", 0, null);
        }
    }

    private static void pause(long millis, Listener listener) throws TransferException {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            if (listener.cancelled()) {
                throw cancelled();
            }
            long remaining = deadline - System.currentTimeMillis();
            try {
                Thread.sleep(Math.max(1, Math.min(100, remaining)));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw cancelled();
            }
        }
    }

    private static TransferException cancelled() {
        return new TransferException(Kind.CANCELLED, "已取消");
    }
}
