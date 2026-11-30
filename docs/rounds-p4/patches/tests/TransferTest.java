package cn.dousave.desktop;

import cn.dousave.app.MediaTransfer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Exercises retry, resume and mirror failover against a local HTTP server.
 * The server is loopback, so the transfer test injects a permissive UrlCheck instead of the
 * production media policy; the policy itself is covered by NetworkPolicy callers elsewhere.
 */
public final class TransferTest {
    private static byte[] payload;

    public static void main(String[] arguments) throws Exception {
        payload = new byte[3_000_000];
        for (int index = 0; index < payload.length; index++) {
            payload[index] = (byte) (index * 31);
        }
        Path directory = Paths.get(arguments[0], "transfer");
        Files.createDirectories(directory);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/flaky", TransferTest::flaky);
        server.createContext("/resume", TransferTest::resume);
        server.createContext("/stale-range", TransferTest::staleRange);
        server.createContext("/mirror", TransferTest::mirror);
        server.createContext("/missing", exchange -> respond(exchange, 404, new byte[0]));
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();

            Path flakyTarget = directory.resolve("flaky.bin");
            final List<String> retries = new ArrayList<>();
            MediaTransfer.Listener recording = new MediaTransfer.Listener() {
                public boolean cancelled() {
                    return false;
                }

                public void progress(long received, long expected) {
                }

                public void retry(int attempt, int attempts, long delayMillis, MediaTransfer.TransferException error) {
                    retries.add(attempt + "/" + attempts + " " + error.kind);
                }
            };
            MediaTransfer.fetch(list(base + "/flaky"), "", new FileTarget(flakyTarget), recording, permissive());
            check(Arrays.equals(payload, Files.readAllBytes(flakyTarget)), "Recovers from two transient failures");
            check(retries.size() == 2 && retries.get(0).startsWith("1/3") && retries.get(1).startsWith("2/3"),
                "Retry callback fires once per backoff with the attempt number");

            Path resumeTarget = directory.resolve("resume.bin");
            MediaTransfer.fetch(list(base + "/resume"), "", new FileTarget(resumeTarget), MediaTransfer.SILENT, permissive());
            check(Arrays.equals(payload, Files.readAllBytes(resumeTarget)), "Range resume produces intact bytes");

            Path staleTarget = directory.resolve("stale.bin");
            MediaTransfer.fetch(list(base + "/stale-range"), "", new FileTarget(staleTarget), MediaTransfer.SILENT, permissive());
            check(Arrays.equals(payload, Files.readAllBytes(staleTarget)), "HTTP 416 restarts the transfer");

            Path mirrorTarget = directory.resolve("mirror.bin");
            MediaTransfer.fetch(list(base + "/missing", base + "/mirror"), "", new FileTarget(mirrorTarget),
                MediaTransfer.SILENT, permissive());
            check(Arrays.equals(payload, Files.readAllBytes(mirrorTarget)), "Fails over to the second mirror");

            try {
                MediaTransfer.fetch(list(base + "/missing"), "", new FileTarget(directory.resolve("nope.bin")),
                    MediaTransfer.SILENT, permissive());
                throw new AssertionError("404 should not be retried into success");
            } catch (MediaTransfer.TransferException expected) {
                check(expected.kind == MediaTransfer.Kind.HTTP && !expected.retryable(),
                    "Permanent HTTP failure is typed and not retryable");
            }

            Thread.currentThread().interrupt();
            try {
                MediaTransfer.fetch(list(base + "/mirror"), "", new FileTarget(directory.resolve("cancel.bin")),
                    MediaTransfer.SILENT, permissive());
                throw new AssertionError("An interrupted thread should cancel the transfer");
            } catch (MediaTransfer.TransferException expected) {
                check(expected.kind == MediaTransfer.Kind.CANCELLED, "Cancellation is reported as its own kind");
            } finally {
                Thread.interrupted();
            }
            System.out.println("Transfer checks passed.");
        } finally {
            server.stop(0);
        }
    }

    private static int flakyCalls;
    private static int resumeCalls;

    private static void flaky(HttpExchange exchange) throws IOException {
        flakyCalls += 1;
        if (flakyCalls < 3) {
            respond(exchange, 503, new byte[0]);
            return;
        }
        respond(exchange, 200, payload);
    }

    private static void resume(HttpExchange exchange) throws IOException {
        resumeCalls += 1;
        String range = exchange.getRequestHeaders().getFirst("Range");
        if (resumeCalls == 1) {
            // Promise the full length but close the stream early, as a dropped connection would.
            exchange.getResponseHeaders().set("Content-Length", Integer.toString(payload.length));
            exchange.sendResponseHeaders(200, payload.length);
            OutputStream body = exchange.getResponseBody();
            body.write(payload, 0, 1_000_000);
            body.flush();
            exchange.close();
            return;
        }
        long start = 0;
        if (range != null && range.startsWith("bytes=")) {
            start = Long.parseLong(range.substring(6, range.indexOf('-')));
        }
        byte[] rest = Arrays.copyOfRange(payload, (int) start, payload.length);
        exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + (payload.length - 1) + "/" + payload.length);
        exchange.sendResponseHeaders(206, rest.length);
        try (OutputStream body = exchange.getResponseBody()) {
            body.write(rest);
        }
        check(start == 1_000_000, "Client resumes from the bytes already written");
    }

    private static void staleRange(HttpExchange exchange) throws IOException {
        if (exchange.getRequestHeaders().getFirst("Range") != null) {
            respond(exchange, 416, new byte[0]);
            return;
        }
        respond(exchange, 200, payload);
    }

    private static void mirror(HttpExchange exchange) throws IOException {
        respond(exchange, 200, payload);
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        } else {
            exchange.close();
        }
    }

    private static List<String> list(String... values) {
        return new ArrayList<>(Arrays.asList(values));
    }

    private static MediaTransfer.UrlCheck permissive() {
        return new MediaTransfer.UrlCheck() {
            @Override
            public void check(URL url) {
            }
        };
    }

    private static final class FileTarget implements MediaTransfer.Target {
        private final Path file;

        FileTarget(Path file) {
            this.file = file;
        }

        @Override
        public long existing() throws IOException {
            return Files.exists(file) ? Files.size(file) : 0;
        }

        @Override
        public OutputStream open(long skipTo) throws IOException {
            if (skipTo <= 0) {
                return Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
            }
            return Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
