package cn.dousave.app;

import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONObject;

/** Xiaohongshu notes: original-image galleries, original video streams and Live Photos. */
public final class XiaohongshuPlatform implements Platform {
    private final PlatformProfile.Xiaohongshu profile;

    public XiaohongshuPlatform() {
        this(PlatformProfile.Xiaohongshu.current());
    }

    /** Explicit profile, used by tests that pin a known adapter version. */
    public XiaohongshuPlatform(PlatformProfile.Xiaohongshu profile) {
        this.profile = profile;
    }

    @Override
    public PlatformProfile profile() {
        return profile;
    }

    @Override
    public String name() {
        return "小红书";
    }

    @Override
    public boolean matches(String url) {
        try {
            String host = URI.create(url).getHost();
            return ShareLink.belongs(host, "xiaohongshu.com") || ShareLink.belongs(host, "xhslink.com")
                || ShareLink.belongs(host, "xhslink.cn");
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    @Override
    public VideoInfo resolve(String link, ResolveContext context) throws Exception {
        HashMap<String, String> headers = new HashMap<>();
        headers.put("User-Agent", profile.mobileAgent);
        HttpClient.Response response = context.http.request(link, "GET", "", profile.home, headers);
        URI finalUri = URI.create(response.url);
        if (finalUri.getPath().equals("/login") && finalUri.getRawQuery() != null) {
            for (String parameter : finalUri.getRawQuery().split("&")) {
                if (parameter.startsWith("redirectPath=")) {
                    String target = URLDecoder.decode(parameter.substring(13), "UTF-8");
                    target = ShareLink.extract(target);
                    if (!ShareLink.belongs(URI.create(target).getHost(), "xiaohongshu.com")) {
                        throw new Exception("小红书分享链接跳转无效");
                    }
                    response = context.http.request(target, "GET", "", profile.home, headers);
                    break;
                }
            }
        }
        if (response.code != 200) {
            throw new Exception("小红书拒绝访问（HTTP " + response.code + "），请使用 App 复制的完整分享链接");
        }
        String id = match(response.url, "/(?:explore|discovery/item|user/profile/[^/]+)/([a-fA-F0-9]{24})");
        if (id.isEmpty()) {
            id = match(response.body, "\"noteId\"\\s*:\\s*\"([a-fA-F0-9]{24})\"");
        }
        JSONObject state;
        try {
            state = VideoResolver.objectAfter(response.body, "window.__INITIAL_STATE__");
        } catch (Exception failure) {
            throw new Exception("小红书未返回作品数据，请从 App 重新复制完整链接（需保留 xsec_token）");
        }
        return parse(state, id, profile);
    }

    public static VideoInfo parse(JSONObject state, String id) throws Exception {
        return parse(state, id, PlatformProfile.Xiaohongshu.current());
    }

    static VideoInfo parse(JSONObject state, String id, PlatformProfile.Xiaohongshu profile) throws Exception {
        JSONObject noteState = state.optJSONObject("note");
        JSONObject map = null;
        if (noteState != null) {
            map = noteState.optJSONObject("noteDetailMap");
        }
        JSONObject note = null;
        if (map != null) {
            JSONObject entry = map.optJSONObject(id);
            if (entry != null) {
                note = entry.optJSONObject("note");
            }
        }
        if (note == null) {
            JSONObject container = state.optJSONObject("noteData");
            if (container != null && container.optJSONObject("data") != null) {
                note = container.getJSONObject("data").optJSONObject("noteData");
            }
        }
        if (note == null || !id.equals(note.optString("noteId", note.optString("note_id")))) {
            throw new Exception("小红书链接已失效或缺少访问参数，请重新复制完整分享链接");
        }
        JSONObject video = note.optJSONObject("video");
        VideoInfo info = new VideoInfo();
        info.platform = "小红书";
        info.referer = profile.home;
        info.id = id;
        info.title = note.optString("title");
        info.description = note.optString("desc");
        if (info.title.isEmpty()) {
            info.title = note.optString("desc", "小红书视频");
        }
        JSONObject user = note.optJSONObject("user");
        info.author = "";
        if (user != null) {
            info.author = user.optString("nickname", user.optString("nickName"));
        }
        info.cover = "";
        JSONArray images = note.optJSONArray("imageList");
        if (images == null) {
            images = note.optJSONArray("images_list");
        }
        if (video == null || !note.optString("type", "video").equals("video")) {
            if (images != null) {
                for (int index = 0; index < images.length(); index++) {
                    JSONObject image = images.optJSONObject(index);
                    if (image == null) {
                        continue;
                    }
                    ArrayList<String> motionUrls = motionSources(image);
                    boolean livePhoto = image.optBoolean("livePhoto") || image.optJSONObject("livePhoto") != null
                        || image.optBoolean("live_photo") || image.optJSONObject("live_photo") != null
                        || !motionUrls.isEmpty();
                    try {
                        ArrayList<String> candidates = imageSources(image, profile);
                        if (info.cover.isEmpty()) {
                            info.cover = candidates.get(0);
                        }
                        info.addStillImage(candidates, index + 1);
                    } catch (Exception error) {
                        if (!livePhoto) {
                            throw error;
                        }
                    }
                    if (livePhoto) {
                        if (motionUrls.isEmpty()) {
                            info.unavailableMotionCount += 1;
                        } else {
                            info.addMotion(motionUrls, index + 1);
                        }
                    }
                }
            }
            return info;
        }
        if (images != null && images.optJSONObject(0) != null) {
            info.cover = imageSources(images.getJSONObject(0), profile).get(0);
        }
        JSONObject media = video.optJSONObject("media");
        if (media != null) {
            JSONObject streams = media.optJSONObject("stream");
            if (streams != null) {
                Iterator<String> codecs = streams.keys();
                while (codecs.hasNext()) {
                    String codec = codecs.next();
                    JSONArray tracks = streams.optJSONArray(codec);
                    if (tracks == null) {
                        continue;
                    }
                    for (int index = 0; index < tracks.length(); index++) {
                        JSONObject track = tracks.optJSONObject(index);
                        if (track == null) {
                            continue;
                        }
                        info.duration = Math.max(info.duration, track.optLong("duration"));
                    }
                }
            }
        }
        JSONObject consumer = video.optJSONObject("consumer");
        if (consumer == null) {
            throw new Exception("小红书未提供原片地址，暂不使用可能带角标的播放流");
        }
        String key = consumer.optString("originVideoKey");
        if (key.isEmpty() || key.contains(":") || key.contains("..")) {
            throw new Exception("小红书未提供原片地址，暂不使用可能带角标的播放流");
        }
        VideoInfo.Variant original = new VideoInfo.Variant();
        original.name = "原始视频源";
        for (String host : profile.videoHosts) {
            VideoInfo.addImageUrl(original.urls, host + key);
        }
        info.variants.add(original);
        if (info.variants.isEmpty()) {
            throw new Exception("小红书没有返回可下载的视频源");
        }
        return info;
    }

    /** Full-resolution original CDN URLs; never falls back to the watermarked H5 display image. */
    public static ArrayList<String> imageSources(JSONObject image) throws Exception {
        return imageSources(image, PlatformProfile.Xiaohongshu.current());
    }

    static ArrayList<String> imageSources(JSONObject image, PlatformProfile.Xiaohongshu profile) throws Exception {
        ArrayList<String> sources = new ArrayList<>();
        String key = image.optString("fileId", image.optString("file_id"));
        if (key.isEmpty()) {
            String address = image.optString("urlDefault", image.optString("url_default",
                image.optString("urlPre", image.optString("url_pre", image.optString("url")))));
            JSONArray alternatives = image.optJSONArray("infoList");
            if (alternatives == null) {
                alternatives = image.optJSONArray("info_list");
            }
            if (address.isEmpty() && alternatives != null) {
                for (int index = 0; index < alternatives.length(); index++) {
                    JSONObject alternative = alternatives.optJSONObject(index);
                    if (alternative == null) {
                        continue;
                    }
                    address = alternative.optString("url");
                    if (!address.isEmpty()) {
                        break;
                    }
                }
            }
            if (!address.isEmpty()) {
                URI uri = URI.create(address);
                String host = uri.getHost();
                if (host != null && ShareLink.belongs(host, "xhscdn.com")) {
                    String path = uri.getPath();
                    int transform = path.indexOf('!');
                    if (transform >= 0) {
                        path = path.substring(0, transform);
                    }
                    // Webpic paths prepend an expiring date and signature before the image key.
                    path = path.replaceFirst("^/[0-9]{12}/[a-fA-F0-9]{32}/", "/");
                    if (path.startsWith("/")) {
                        key = path.substring(1);
                    }
                }
            }
        }
        if (!key.matches("[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-]+)*")) {
            throw new Exception("小红书未提供可识别的原图地址，请重新复制完整分享链接");
        }
        for (String host : profile.imageHosts) {
            VideoInfo.addImageUrl(sources, host + key);
        }
        return sources;
    }

    public static ArrayList<String> motionSources(JSONObject image) {
        ArrayList<String> urls = new ArrayList<>();
        JSONObject streams = image.optJSONObject("stream");
        JSONObject livePhoto = image.optJSONObject("livePhoto");
        if (livePhoto == null) {
            livePhoto = image.optJSONObject("live_photo");
        }
        if (livePhoto != null) {
            JSONObject media = livePhoto.optJSONObject("media");
            if (media != null && media.optJSONObject("stream") != null) {
                streams = media.optJSONObject("stream");
            } else if (livePhoto.optJSONObject("stream") != null) {
                streams = livePhoto.optJSONObject("stream");
            }
        }
        if (streams == null) {
            return urls;
        }
        for (String codec : new String[] {"h264", "h265", "av1"}) {
            JSONArray tracks = streams.optJSONArray(codec);
            if (tracks == null) {
                continue;
            }
            for (int index = 0; index < tracks.length(); index++) {
                JSONObject track = tracks.optJSONObject(index);
                if (track == null || track.optBoolean("isDrm") || track.optInt("isDrm") != 0) {
                    continue;
                }
                JSONArray backups = track.optJSONArray("backupUrls");
                if (backups == null) {
                    backups = track.optJSONArray("backup_urls");
                }
                VideoInfo.addUnmarkedUrl(urls, track.optString("masterUrl", track.optString("master_url")));
                if (backups != null) {
                    for (int position = 0; position < backups.length(); position++) {
                        VideoInfo.addUnmarkedUrl(urls, backups.optString(position));
                    }
                }
            }
        }
        return urls;
    }

    private static String match(String value, String expression) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(expression).matcher(value);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }
}
