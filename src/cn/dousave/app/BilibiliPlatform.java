package cn.dousave.app;

import java.net.URI;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bilibili videos, including multi-part collections. A multi-part link lists every part from
 * the "pages" metadata; each part's playurl is fetched only when {@link #loadPart} is called.
 */
public final class BilibiliPlatform implements Platform {
    private final PlatformProfile.Bilibili profile;

    public BilibiliPlatform() {
        this(PlatformProfile.Bilibili.current());
    }

    /** Explicit profile, used by tests that pin a known adapter version. */
    public BilibiliPlatform(PlatformProfile.Bilibili profile) {
        this.profile = profile;
    }

    @Override
    public PlatformProfile profile() {
        return profile;
    }

    @Override
    public String name() {
        return "B站";
    }

    @Override
    public boolean matches(String url) {
        try {
            String host = URI.create(url).getHost();
            return ShareLink.belongs(host, "bilibili.com") || ShareLink.belongs(host, "b23.tv");
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    @Override
    public VideoInfo resolve(String link, ResolveContext context) throws Exception {
        String resolved = link;
        if (ShareLink.belongs(URI.create(link).getHost(), "b23.tv")) {
            resolved = context.http.get(link, profile.home).url;
        }
        String bvid = match(resolved, "(?i)(BV[0-9a-z]{10})");
        String aid = match(resolved, "(?i)/video/av([0-9]+)");
        String query;
        if (!bvid.isEmpty()) {
            query = "bvid=" + bvid;
        } else if (!aid.isEmpty()) {
            query = "aid=" + aid;
        } else {
            throw new Exception("请使用B站普通视频的 BV、av 或 b23.tv 链接");
        }
        HashMap<String, String> headers = new HashMap<>();
        if (!context.biliCookie.isEmpty()) {
            headers.put("Cookie", context.biliCookie);
            JSONObject account = VideoResolver.json(context.http.request(
                profile.nav, "GET", "", profile.home, headers));
            if (account.optJSONObject("data") == null || !account.getJSONObject("data").optBoolean("isLogin")) {
                throw new Exception("B站登录已失效，请点击B站登录后重新解析");
            }
        }
        JSONObject metadata = VideoResolver.json(context.http.request(
            profile.view + "?" + query, "GET", "", profile.home, headers));
        if (metadata.optInt("code", -1) != 0) {
            throw new Exception("B站作品不可用：" + metadata.optString("message"));
        }
        JSONObject data = metadata.getJSONObject("data");
        JSONArray pages = data.getJSONArray("pages");
        int selectedPage = 1;
        String pageNumber = match(resolved, "[?&]p=(\\d+)");
        if (!pageNumber.isEmpty()) {
            selectedPage = Integer.parseInt(pageNumber);
        }
        if (selectedPage < 1 || selectedPage > pages.length()) {
            throw new Exception("B站分P编号超出范围");
        }
        boolean multi = pages.length() > 1;
        VideoInfo info;
        if (!multi) {
            info = parsePart(data, pages.getJSONObject(0), headers, context.http, profile);
            // Bilibili metadata has no gallery, so the only image a part can carry is its cover.
            for (VideoInfo.GalleryEntry entry : info.images) {
                entry.cover = true;
            }
            applyParts(info, 1, false);
        } else {
            JSONObject selected = pages.getJSONObject(selectedPage - 1);
            String firstTitle = data.optString("title", "B站视频") + " · " + selected.optString("part");
            info = emptyInfo(data, firstTitle);
            for (int index = 0; index < pages.length(); index++) {
                JSONObject page = pages.getJSONObject(index);
                VideoInfo.Variant placeholder = new VideoInfo.Variant();
                placeholder.part = "P" + (index + 1) + " · ";
                placeholder.description = titleOf(data, page);
                placeholder.name = page.optString("part", "分P " + (index + 1));
                placeholder.biliPage = page.optInt("page", index + 1);
                if (index + 1 == selectedPage) {
                    placeholder.biliSelected = true;
                }
                info.variants.add(placeholder);
            }
        }
        if (context.biliCookie.isEmpty()) {
            info.qualityMessage = "当前为B站访客画质；登录后重新解析可获取账号可用的高清画质";
        } else {
            info.qualityMessage = "已获取B站登录账号可用画质";
        }
        return info;
    }

    @Override
    public VideoInfo loadPart(VideoInfo info, VideoInfo.Variant placeholder, ResolveContext context)
        throws Exception {
        return loadPart(info, placeholder, context.http, context.biliCookie, profile);
    }

    /** Static form kept for the legacy VideoResolver entry point and the existing tests. */
    public static VideoInfo loadPart(VideoInfo info, VideoInfo.Variant placeholder, VideoResolver.Transport transport,
                                     String biliCookie) throws Exception {
        return loadPart(info, placeholder, transport, biliCookie, PlatformProfile.Bilibili.current());
    }

    static VideoInfo loadPart(VideoInfo info, VideoInfo.Variant placeholder, VideoResolver.Transport transport,
                              String biliCookie, PlatformProfile.Bilibili profile) throws Exception {
        if (placeholder.biliPage <= 0) {
            throw new IllegalArgumentException("该视频不是B站分P");
        }
        JSONObject data = new JSONObject();
        data.put("bvid", info.biliBvid);
        data.put("title", info.title);
        data.put("desc", info.description);
        data.put("pic", info.cover);
        data.put("owner", new JSONObject().put("name", info.author));
        JSONArray pages = new JSONArray();
        for (JSONObject page : info.biliPages) {
            pages.put(page);
        }
        data.put("pages", pages);
        JSONObject page = null;
        for (int index = 0; index < info.biliPages.size(); index++) {
            JSONObject candidate = info.biliPages.get(index);
            if (candidate.optInt("page", index + 1) == placeholder.biliPage) {
                page = candidate;
                break;
            }
        }
        if (page == null) {
            throw new IllegalStateException("找不到该分P");
        }
        HashMap<String, String> headers = new HashMap<>();
        if (!biliCookie.isEmpty()) {
            headers.put("Cookie", biliCookie);
        }
        return parsePart(data, page, headers, transport, profile);
    }

    private static VideoInfo parsePart(JSONObject data, JSONObject page, HashMap<String, String> headers,
                                       VideoResolver.Transport transport) throws Exception {
        return parsePart(data, page, headers, transport, PlatformProfile.Bilibili.current());
    }

    private static VideoInfo parsePart(JSONObject data, JSONObject page, HashMap<String, String> headers,
                                       VideoResolver.Transport transport, PlatformProfile.Bilibili profile)
        throws Exception {
        String playQuery = "bvid=" + data.getString("bvid") + "&cid=" + page.getLong("cid") + profile.playQueryTail;
        JSONObject playback = VideoResolver.json(transport.request(
            profile.playUrl + "?" + playQuery, "GET", "", profile.home, headers));
        if (playback.optInt("code", -1) != 0) {
            throw new Exception("B站播放接口返回：" + playback.optString("message"));
        }
        return parseBili(data, page, playback.getJSONObject("data"));
    }

    public static VideoInfo parseBili(JSONObject metadata, JSONObject page, JSONObject play) throws Exception {
        VideoInfo info = new VideoInfo();
        info.platform = "B站";
        info.referer = "https://www.bilibili.com/";
        info.id = metadata.getString("bvid") + "_" + page.optInt("page", 1);
        info.title = metadata.optString("title", "B站视频");
        info.description = metadata.optString("desc");
        if (metadata.optInt("videos") > 1) {
            info.title += " · " + page.optString("part");
        }
        info.cover = metadata.optString("pic");
        info.author = "";
        if (metadata.optJSONObject("owner") != null) {
            info.author = metadata.optJSONObject("owner").optString("name");
        }
        info.duration = play.optLong("timelength", page.optLong("duration") * 1000);
        JSONObject dash = play.optJSONObject("dash");
        if (dash != null) {
            JSONArray videos = dash.optJSONArray("video");
            JSONArray audio = dash.optJSONArray("audio");
            JSONObject bestAudio = null;
            if (audio != null) {
                for (int index = 0; index < audio.length(); index++) {
                    JSONObject track = audio.getJSONObject(index);
                    if (track.optString("mimeType", track.optString("mime_type")).contains("mp4")) {
                        if (bestAudio == null || track.optLong("bandwidth") > bestAudio.optLong("bandwidth")) {
                            bestAudio = track;
                        }
                    }
                }
            }
            if (videos != null) {
                for (int index = 0; index < videos.length(); index++) {
                    JSONObject track = videos.getJSONObject(index);
                    String codecs = track.optString("codecs");
                    boolean hevc = codecs.startsWith("hev1") || codecs.startsWith("hvc1");
                    if (!codecs.startsWith("avc") && !hevc) {
                        continue;
                    }
                    VideoInfo.Variant variant = new VideoInfo.Variant();
                    variant.hevc = hevc;
                    variant.width = track.optInt("width");
                    variant.height = track.optInt("height");
                    if (variant.width <= 0 || variant.height <= 0) {
                        continue;
                    }
                    variant.bitrate = track.optLong("bandwidth");
                    addTrackUrls(variant.urls, track);
                    if (bestAudio != null) {
                        addTrackUrls(variant.audioUrls, bestAudio);
                    }
                    if (!variant.urls.isEmpty() && !variant.audioUrls.isEmpty()) {
                        info.variants.add(variant);
                    }
                }
            }
        }
        JSONArray durl = play.optJSONArray("durl");
        if (info.variants.isEmpty() && durl != null && durl.length() == 1) {
            JSONObject track = durl.getJSONObject(0);
            VideoInfo.Variant variant = new VideoInfo.Variant();
            variant.name = play.optInt("quality") + " 档 · 完整视频";
            variant.bytes = track.optLong("size");
            addUrl(variant.urls, track.optString("url"));
            addUrls(variant.urls, track.optJSONArray("backup_url"));
            if (!variant.urls.isEmpty()) {
                info.variants.add(variant);
            }
        }
        if (info.variants.isEmpty()) {
            throw new Exception("B站没有返回可保存的普通视频流，付费或受限作品暂不支持");
        }
        Collections.sort(info.variants, new Comparator<VideoInfo.Variant>() {
            @Override
            public int compare(VideoInfo.Variant left, VideoInfo.Variant right) {
                int resolution = Long.compare((long) right.width * right.height, (long) left.width * left.height);
                if (resolution != 0) {
                    return resolution;
                }
                if (left.hevc != right.hevc) {
                    if (left.hevc) {
                        return 1;
                    }
                    return -1;
                }
                return Long.compare(right.bitrate, left.bitrate);
            }
        });
        return info;
    }

    /**
     * Labels the variants and gallery entries collected from every Bilibili part and sorts
     * them by part, then by quality. Multi-part links keep the existing "P1/2/3" wording, so
     * the desktop selection list can group and download individual parts.
     */
    public static void applyParts(VideoInfo info, int selectedPart, boolean multi) throws Exception {
        if (multi) {
            for (VideoInfo.Variant variant : info.variants) {
                if (variant.part.isEmpty()) {
                    variant.part = "P" + selectedPart + " · ";
                    variant.description = info.title;
                }
            }
            for (VideoInfo.GalleryEntry entry : info.images) {
                if (entry.group.isEmpty()) {
                    entry.group = "P" + selectedPart;
                }
            }
        }
        Collections.sort(info.variants, new Comparator<VideoInfo.Variant>() {
            /** Part order first, then the existing quality order inside each part. */
            @Override
            public int compare(VideoInfo.Variant left, VideoInfo.Variant right) {
                int part = Integer.compare(partNumber(left.part), partNumber(right.part));
                if (part != 0) {
                    return part;
                }
                int resolution = Long.compare((long) right.width * right.height, (long) left.width * left.height);
                if (resolution != 0) {
                    return resolution;
                }
                if (left.hevc != right.hevc) {
                    if (left.hevc) {
                        return 1;
                    }
                    return -1;
                }
                return Long.compare(right.bitrate, left.bitrate);
            }
        });
    }

    private static int partNumber(String part) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^P(\\d+)").matcher(part);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return 0;
    }

    private static VideoInfo emptyInfo(JSONObject data, String title) {
        VideoInfo info = new VideoInfo();
        info.platform = "B站";
        info.referer = "https://www.bilibili.com/";
        info.id = data.optString("bvid") + "_1";
        info.title = title;
        info.description = data.optString("desc");
        info.cover = data.optString("pic");
        info.author = "";
        if (data.optJSONObject("owner") != null) {
            info.author = data.optJSONObject("owner").optString("name");
        }
        JSONArray pages = data.optJSONArray("pages");
        info.biliBvid = data.optString("bvid");
        if (pages != null) {
            for (int index = 0; index < pages.length(); index++) {
                JSONObject page = pages.optJSONObject(index);
                if (page != null) {
                    info.biliPages.add(page);
                }
            }
        }
        return info;
    }

    private static String titleOf(JSONObject data, JSONObject page) {
        String base = data.optString("title", "B站视频");
        String part = page.optString("part");
        return part.isEmpty() ? base : base + " · " + part;
    }

    private static void addTrackUrls(java.util.ArrayList<String> target, JSONObject track) {
        addUrl(target, track.optString("baseUrl", track.optString("base_url")));
        addUrls(target, track.optJSONArray("backupUrl"));
        addUrls(target, track.optJSONArray("backup_url"));
    }

    private static void addUrls(java.util.ArrayList<String> urls, JSONArray source) {
        if (source != null) {
            for (int index = 0; index < source.length(); index++) {
                addUrl(urls, source.optString(index));
            }
        }
    }

    private static void addUrl(java.util.ArrayList<String> urls, String url) {
        if (url.startsWith("http://")) {
            url = "https://" + url.substring(7);
        }
        if (url.startsWith("//")) {
            url = "https:" + url;
        }
        if (url.startsWith("https://") && !urls.contains(url)) {
            urls.add(url);
        }
    }

    private static String match(String value, String expression) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(expression).matcher(value);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }
}
