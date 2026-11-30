package cn.dousave.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONObject;

/** Douyin videos, photo galleries and articles, including the URL-less share command. */
public final class DouyinPlatform implements Platform {
    /** The query fields after aweme_id; version/client values are what a site update touches. */
    private static final String QUERY_TAIL =
        "&pc_client_type=1&version_code=170400&version_name=17.4.0&cookie_enabled=true"
        + "&screen_width=1920&screen_height=1080&browser_language=zh-CN&browser_platform=Win32&browser_name=Chrome"
        + "&browser_version=131.0.0.0&browser_online=true&engine_name=Blink&engine_version=131.0.0.0"
        + "&os_name=Windows&os_version=10&platform=PC&msToken=";

    private final PlatformProfile.Douyin profile;

    public DouyinPlatform() {
        this(PlatformProfile.Douyin.current());
    }

    /** Explicit profile, used by tests that pin a known adapter version. */
    public DouyinPlatform(PlatformProfile.Douyin profile) {
        this.profile = profile;
    }

    @Override
    public PlatformProfile profile() {
        return profile;
    }

    @Override
    public String name() {
        return "抖音";
    }

    @Override
    public boolean matches(String url) {
        try {
            return ShareLink.isDouyin(java.net.URI.create(url).getHost());
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    @Override
    public VideoInfo resolve(String link, ResolveContext context) throws Exception {
        String id = ShareLink.videoId(link);
        if (id.isEmpty()) {
            id = ShareLink.videoId(context.http.get(link, profile.home).url);
        }
        if (id.isEmpty()) {
            throw new Exception("未识别到抖音作品编号，请使用完整分享链接或文章口令");
        }
        String registration = "{\"region\":\"cn\",\"aid\":1768,\"needFid\":false,\"service\":\"www.iesdouyin.com\",\"migrate_info\":{\"ticket\":\"\",\"source\":\"node\"},\"cbUrlProtocol\":\"https\",\"union\":true}";
        try {
            context.http.request(profile.guestRegister, "POST", registration, profile.home, null);
        } catch (Exception ignored) {
            // Public share-page fallback remains available if guest registration fails.
        }
        String query = profile.query + id + QUERY_TAIL;
        String signature = DouyinSigner.sign(query, HttpClient.AGENT);
        HashMap<String, String> headers = new HashMap<>();
        headers.put(profile.argusHeader, "0");
        String guest = context.http.cookie(profile.guestCookieHost);
        if (!guest.isEmpty()) {
            headers.put("Cookie", guest);
        }
        String error = "";
        try {
            HttpClient.Response response = context.http.request(
                profile.detail + "?" + query + "&a_bogus=" + encode(signature),
                "GET", "", profile.videoRefererPrefix + id, headers);
            if (!response.body.isEmpty()) {
                return VideoInfo.parse(response.body, id);
            }
            error = "HTTP " + response.code + " 空响应";
        } catch (Exception failure) {
            error = failure.getMessage();
        }
        HttpClient.Response share = context.http.get(profile.sharePage + id + "/", profile.home);
        try {
            JSONObject state = VideoResolver.objectAfter(share.body, "window._ROUTER_DATA");
            JSONObject detail = find(state, id, 0);
            if (detail != null) {
                return VideoInfo.parse(new JSONObject().put("aweme_detail", detail).toString(), id);
            }
        } catch (Exception ignored) {
            // Report a bounded native error instead of opening a CAPTCHA page.
        }
        throw new Exception("抖音暂未返回作品内容（" + error + "）。请稍后重试或切换网络");
    }

    /**
     * Converts a URL-less share command into an article link through the public token service.
     * Only the extracted token is sent; no share text or platform cookie leaves the machine.
     */
    String resolveCommand(String command) throws Exception {
        HttpClient.Response response;
        try {
            response = new HttpClientTransport().get(
                profile.tokenService + "?code=" + encode(command), "");
        } catch (Exception error) {
            throw new Exception("抖音口令转换服务暂不可用，请稍后重试，或粘贴作品的网页链接");
        }
        return profile.articlePrefix + parseCommandResponse(response.code, response.body);
    }

    /** Validates the token service reply; kept static for the regression tests. */
    public static String parseCommandResponse(int status, String body) throws Exception {
        if (status != 200 || body.trim().isEmpty()) {
            throw new Exception("抖音口令转换服务暂不可用，请稍后重试或使用网页链接");
        }
        JSONObject response;
        try {
            response = new JSONObject(body);
        } catch (Exception error) {
            throw new Exception("抖音口令转换服务返回了无效数据");
        }
        JSONObject data = response.optJSONObject("data");
        if (response.optInt("code") != 200 || data == null) {
            throw new Exception("抖音口令未能转换，请从抖音重新复制完整口令，或使用网页链接");
        }
        String id = data.optString("item_id");
        if (!id.matches("[0-9]{10,25}")) {
            throw new Exception("口令没有对应的抖音作品编号，请改用作品网页链接");
        }
        return id;
    }

    /** Depth-limited search for the requested item inside the share page's embedded state. */
    private static JSONObject find(Object value, String id, int depth) {
        if (depth > 12) {
            return null;
        }
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            if (id.equals(object.optString("aweme_id")) && (object.optJSONObject("video") != null
                || object.optJSONObject("article_info") != null || object.optJSONArray("images") != null)) {
                return object;
            }
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                JSONObject found = find(object.opt(keys.next()), id, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int index = 0; index < array.length(); index++) {
                JSONObject found = find(array.opt(index), id, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String encode(String value) throws Exception {
        return java.net.URLEncoder.encode(value, "UTF-8");
    }
}
