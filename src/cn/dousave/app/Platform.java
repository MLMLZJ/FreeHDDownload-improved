package cn.dousave.app;

/**
 * One supported source (Douyin, Xiaohongshu, Bilibili). Splitting the resolver into platforms
 * keeps the dispatch in {@link VideoResolver} tiny and lets each platform be tested on its own.
 *
 * <p>Implementations must be stateless: the per-call state can point at a different transport.
 */
public interface Platform {
    /** Name shown in the UI and used by {@link ShareLink#platform(String)}. */
    String name();

    /** True when this platform owns the given page URL. */
    boolean matches(String url);

    /**
     * Fetches the item metadata. Multi-video links may return placeholders whose streams are
     * fetched later through {@link #loadPart}; single-video links fetch their stream now.
     */
    VideoInfo resolve(String url, ResolveContext context) throws Exception;

    /** Fetches a placeholder's stream on demand. Default: the platform has no parts. */
    default VideoInfo loadPart(VideoInfo info, VideoInfo.Variant part, ResolveContext context)
        throws Exception {
        throw new UnsupportedOperationException(name() + " 不支持按分P下载");
    }

    /** The adapter profile this implementation is built against, recorded for diagnostics. */
    PlatformProfile profile();
}
