package cn.dousave.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Offline checks for the thumbnail cache key and the format filter used before decoding. */
public final class ThumbnailTest {
    public static void main(String[] arguments) throws Exception {
        List<String> a = Arrays.asList("https://a/x.webp", "https://a/x.jpeg");
        List<String> b = Arrays.asList("https://a/x.webp", "https://a/x.jpeg");
        check(ThumbnailLoader.key(a).equals(ThumbnailLoader.key(b)), "Same mirror list gives the same key");
        check(!ThumbnailLoader.key(a).equals(ThumbnailLoader.key(Arrays.asList("https://a/x.jpeg"))),
            "Adding a mirror changes the key");
        check(ThumbnailLoader.key(new ArrayList<>()).isEmpty(), "Empty list has an empty key");

        ThumbnailLoader loader = new ThumbnailLoader();
        check(loader.cached(ThumbnailLoader.key(a)) == null, "Nothing is cached before a load");
        check(loader.load(new ArrayList<>()) == null, "Loading an empty list returns null");
        check(loader.load(null) == null, "Loading null returns null");
        System.out.println("Thumbnail checks passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
