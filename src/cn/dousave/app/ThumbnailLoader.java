package cn.dousave.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Downloads a small preview for one gallery entry and caches it in memory.
 *
 * <p>Thumbnails are loaded on demand (when the user looks at an item), never for the whole
 * gallery up front: a 20-image post would otherwise fire 20 CDN requests at once and risk the
 * platform rate-limiting the account. The cache is a bounded LRU so memory stays predictable.
 *
 * <p>A gallery entry carries several mirror URLs. The cache is keyed by the whole mirror list,
 * not by whichever mirror happened to succeed, so the UI can look a preview up by the same
 * key before any download has run.
 */
public final class ThumbnailLoader {
    /** Largest preview edge, in pixels; the caller may downscale further. */
    public static final int MAX_EDGE = 240;
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int CACHE_SIZE = 64;

    private final Map<String, byte[]> cache = Collections.synchronizedMap(
        new LinkedHashMap<String, byte[]>(CACHE_SIZE, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                return size() > CACHE_SIZE;
            }
        });

    /** Stable cache key for a mirror list; the UI and the loader must use the same one. */
    public static String key(List<String> urls) {
        return urls == null || urls.isEmpty() ? "" : String.join("\n", urls);
    }

    /** Cached bytes for a mirror list, or null. */
    public byte[] cached(String key) {
        return key.isEmpty() ? null : cache.get(key);
    }

    /**
     * Fetches the first usable mirror. Returns compressed image bytes (the UI decodes them), or
     * null when every mirror fails. The caller runs this off the UI thread.
     */
    public byte[] load(List<String> urls) {
        String cacheKey = key(urls);
        if (cacheKey.isEmpty()) {
            return null;
        }
        byte[] hit = cache.get(cacheKey);
        if (hit != null) {
            return hit;
        }
        // Try mirrors that are not WebP first: the JDK has no WebP decoder, and platforms such
        // as Douyin list a .webp mirror ahead of an equivalent .jpeg one. A WebP mirror is
        // still tried last, so the signature check in download() keeps it honest.
        for (String url : ordered(urls)) {
            try {
                byte[] bytes = download(url);
                if (bytes != null) {
                    cache.put(cacheKey, bytes);
                    return bytes;
                }
            } catch (Exception ignored) {
                // Try the next mirror; a missing preview must never block saving.
            }
        }
        return null;
    }

    /** Formats the desktop runtime can decode without extra libraries. */
    private static boolean decodable(byte[] bytes) {
        return isJpeg(bytes) || isPng(bytes) || isGif(bytes);
    }

    private static boolean isJpeg(byte[] b) {
        return b.length > 2 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8;
    }

    private static boolean isPng(byte[] b) {
        return b.length > 4 && (b[0] & 255) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    private static boolean isGif(byte[] b) {
        return b.length > 3 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F';
    }

    /** Non-WebP mirrors first (stable order), then the rest. */
    private static List<String> ordered(List<String> urls) {
        java.util.ArrayList<String> preferred = new java.util.ArrayList<>();
        java.util.ArrayList<String> fallback = new java.util.ArrayList<>();
        for (String url : urls) {
            if (url == null || !url.startsWith("https://")) {
                continue;
            }
            (url.toLowerCase(java.util.Locale.ROOT).contains(".webp") ? fallback : preferred).add(url);
        }
        preferred.addAll(fallback);
        return preferred;
    }

    private static byte[] download(String url) throws Exception {
        URL address = new URL(url);
        NetworkPolicy.check(address, true);
        HttpURLConnection connection = (HttpURLConnection) address.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", HttpClient.AGENT);
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code != 200) {
                return null;
            }
            long length = connection.getContentLengthLong();
            if (length > MAX_BYTES) {
                return null;
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > MAX_BYTES) {
                        return null;
                    }
                    output.write(buffer, 0, count);
                }
                byte[] bytes = output.toByteArray();
                // Reject what the JDK cannot decode (notably WebP) so the caller can try the
                // next mirror instead of rendering a blank tile.
                return decodable(bytes) ? bytes : null;
            }
        } finally {
            connection.disconnect();
        }
    }
}
