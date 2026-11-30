package cn.dousave.app;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Entry point for resolving a share link. Platform-specific work lives in {@link Platform}
 * implementations; this class only handles the URL-less Douyin command, dispatch, the shared
 * "use the cover as a one-image gallery" rule, and the legacy static helpers the tests and
 * the Android UI still call directly.
 */
public final class VideoResolver {
    /** Minimal transfer surface, injectable so platform orchestration is testable offline. */
    public interface Transport {
        HttpClient.Response request(String url, String method, String body, String referer,
                                    HashMap<String, String> headers) throws Exception;

        default HttpClient.Response get(String url, String referer) throws Exception {
            return request(url, "GET", "", referer, null);
        }

        /** Cookie jar contents for the guest registration host; tests may return "". */
        default String cookie(String url) {
            return "";
        }
    }

    private final Transport http;
    private final String biliCookie;
    private final List<Platform> platforms;

    public VideoResolver() {
        this("");
    }

    public VideoResolver(String biliCookie) {
        this(biliCookie, new HttpClientTransport());
    }

    public VideoResolver(String biliCookie, Transport http) {
        this(biliCookie, http, Platforms.all());
    }

    /** Explicit platform list; the order is the dispatch order. */
    public VideoResolver(String biliCookie, Transport http, List<Platform> platforms) {
        this.biliCookie = BiliLogin.sessionCookie(biliCookie);
        this.http = http;
        this.platforms = platforms;
    }

    public VideoInfo resolve(String text) throws Exception {
        // Anonymous class instead of a lambda: the Android build compiles with -source 8 and
        // an android.jar bootclasspath that has no LambdaMetafactory, so lambdas do not link.
        String link = ShareLink.parseInput(text, new java.util.function.Predicate<String>() {
            @Override
            public boolean test(String host) {
                for (Platform platform : platforms) {
                    if (platform.matches("https://" + host + "/")) {
                        return true;
                    }
                }
                return false;
            }
        });
        String command = ShareLink.commandCode(link);
        if (!command.isEmpty()) {
            link = new DouyinPlatform().resolveCommand(command);
        }
        ResolveContext context = new ResolveContext(http, biliCookie);
        Platform platform = dispatch(link);
        VideoInfo result;
        try {
            result = platform.resolve(link, context);
        } catch (Exception error) {
            // Append the adapter version so a failure points at the profile that needs updating.
            throw new Exception(error.getMessage() + "（" + platform.profile() + "）", error);
        }
        result.profile = platform.profile().toString();
        result.sourceLink = link;
        result.biliCookie = biliCookie;
        if (result.images.isEmpty() && result.unavailableMotionCount == 0
            && result.cover != null && !result.cover.isEmpty()) {
            ArrayList<String> coverSources = new ArrayList<>();
            VideoInfo.addImageUrl(coverSources, result.cover);
            if (!coverSources.isEmpty()) {
                result.addStillImage(coverSources);
                result.images.get(result.images.size() - 1).cover = true;
            }
        }
        return result;
    }

    /** Resolves a multi-part placeholder, e.g. a Bilibili part fetched after the user picks it. */
    public VideoInfo loadPart(VideoInfo info, VideoInfo.Variant part) throws Exception {
        return dispatch(info.sourceLink).loadPart(info, part, new ResolveContext(http, biliCookie));
    }

    private Platform dispatch(String url) {
        for (Platform platform : platforms) {
            if (platform.matches(url)) {
                return platform;
            }
        }
        throw new IllegalArgumentException("请粘贴抖音、小红书或B站的完整分享链接");
    }

    // ---- Legacy static helpers kept for the Android UI and the regression tests ----

    /** Instance convenience used by the desktop callers. */
    public VideoInfo loadBiliPart(VideoInfo info, VideoInfo.Variant placeholder) throws Exception {
        return BilibiliPlatform.loadPart(info, placeholder, http, biliCookie);
    }

    /** Bilibili multi-part merge, sorted by part then quality. */
    public static void applyBiliParts(VideoInfo info, int selectedPart, boolean multi) throws Exception {
        BilibiliPlatform.applyParts(info, selectedPart, multi);
    }

    public static VideoInfo loadBiliPart(VideoInfo info, VideoInfo.Variant placeholder,
                                         Transport transport, String biliCookie) throws Exception {
        return BilibiliPlatform.loadPart(info, placeholder, transport, biliCookie);
    }

    public static VideoInfo parseBili(JSONObject metadata, JSONObject page, JSONObject play) throws Exception {
        return BilibiliPlatform.parseBili(metadata, page, play);
    }

    public static VideoInfo parseXhs(JSONObject state, String id) throws Exception {
        return XiaohongshuPlatform.parse(state, id);
    }

    public static ArrayList<String> xhsImageSources(JSONObject image) throws Exception {
        return XiaohongshuPlatform.imageSources(image);
    }

    public static ArrayList<String> xhsMotionSources(JSONObject image) {
        return XiaohongshuPlatform.motionSources(image);
    }

    public static String parseCommandResponse(int status, String body) throws Exception {
        return DouyinPlatform.parseCommandResponse(status, body);
    }

    public static JSONObject json(HttpClient.Response response) throws Exception {
        if (response.code != 200 || response.body.isEmpty()) {
            throw new Exception("平台返回 HTTP " + response.code + "，请稍后重试");
        }
        return new JSONObject(response.body);
    }

    public static JSONObject objectAfter(String text, String marker) throws Exception {
        int markerPosition = text.indexOf(marker);
        if (markerPosition < 0) {
            throw new Exception("页面未提供作品数据");
        }
        int start = text.indexOf('{', markerPosition + marker.length());
        boolean quoted = false;
        boolean escaped = false;
        int depth = 0;
        StringBuilder json = new StringBuilder();
        for (int index = start; index >= 0 && index < text.length(); index++) {
            char character = text.charAt(index);
            if (!quoted && text.startsWith("undefined", index)) {
                json.append("null");
                index += 8;
                continue;
            }
            json.append(character);
            if (quoted) {
                if (escaped) {
                    escaped = false;
                } else if (character == '\\') {
                    escaped = true;
                } else if (character == '"') {
                    quoted = false;
                }
            } else if (character == '"') {
                quoted = true;
            } else if (character == '{') {
                depth += 1;
            } else if (character == '}') {
                depth -= 1;
                if (depth == 0) {
                    return new JSONObject(json.toString());
                }
            }
        }
        throw new Exception("作品数据不完整");
    }

    private static String match(String value, String expression) {
        Matcher matcher = Pattern.compile(expression).matcher(value);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    private static String encode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }
}
