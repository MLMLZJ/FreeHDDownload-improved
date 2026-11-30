package cn.dousave.app;

/**
 * Versioned, compiled-in adapter settings for one platform.
 *
 * <p>Everything a platform is likely to need changed when the site updates (endpoints, query
 * parameters, headers, client version) lives here rather than being scattered through the
 * platform class. A platform failure can then be traced to a profile version, and a fix is a
 * single-file edit shipped with the next release — no remote code loading.
 *
 * <p>Profiles are immutable value objects; {@link #toString()} is meant for diagnostics.
 */
public abstract class PlatformProfile {
    /** Bumped whenever any field below changes; shown in parse failures for triage. */
    public final int version;
    public final String label;

    PlatformProfile(int version, String label) {
        this.version = version;
        this.label = label;
    }

    @Override
    public String toString() {
        return label + " v" + version;
    }

    /** Douyin web client shape: endpoints plus the query parameters the signer covers. */
    public static final class Douyin extends PlatformProfile {
        public final String home;
        public final String guestRegister;
        public final String guestCookieHost;
        public final String detail;
        public final String sharePage;
        public final String videoRefererPrefix;
        public final String tokenService;
        public final String articlePrefix;
        /** Query prefix (no msToken/a_bogus) and the client fields, kept together for the signer. */
        public final String query;
        public final String agentName;
        public final String argusHeader;

        public Douyin(int version, String label, String home, String guestRegister, String guestCookieHost,
                      String detail, String sharePage, String videoRefererPrefix, String tokenService,
                      String articlePrefix, String query, String agentName, String argusHeader) {
            super(version, label);
            this.home = home;
            this.guestRegister = guestRegister;
            this.guestCookieHost = guestCookieHost;
            this.detail = detail;
            this.sharePage = sharePage;
            this.videoRefererPrefix = videoRefererPrefix;
            this.tokenService = tokenService;
            this.articlePrefix = articlePrefix;
            this.query = query;
            this.agentName = agentName;
            this.argusHeader = argusHeader;
        }

        /** The shipped profile; bump {@code version} and this constant together on a fix. */
        public static Douyin current() {
            return new Douyin(1, "抖音-web", "https://www.douyin.com/",
                "https://ttwid.bytedance.com/ttwid/union/register/", "https://ttwid.bytedance.com/",
                "https://www.douyin.com/aweme/v1/web/aweme/detail/",
                "https://www.iesdouyin.com/share/video/", "https://www.douyin.com/video/",
                "https://parse-api.sokoko.org/api/douyin/resolve",
                "https://www.douyin.com/article/",
                "device_platform=webapp&aid=6383&channel=channel_pc_web&aweme_id=",
                "browser_version=131.0.0.0", "x-tt-argus");
        }
    }

    /** Bilibili web API endpoints and the playurl quality parameters. */
    public static final class Bilibili extends PlatformProfile {
        public final String home;
        public final String nav;
        public final String view;
        public final String playUrl;
        public final String playQueryTail;

        public Bilibili(int version, String label, String home, String nav, String view, String playUrl,
                        String playQueryTail) {
            super(version, label);
            this.home = home;
            this.nav = nav;
            this.view = view;
            this.playUrl = playUrl;
            this.playQueryTail = playQueryTail;
        }

        public static Bilibili current() {
            return new Bilibili(1, "B站-web", "https://www.bilibili.com/",
                "https://api.bilibili.com/x/web-interface/nav",
                "https://api.bilibili.com/x/web-interface/view",
                "https://api.bilibili.com/x/player/playurl",
                "&qn=127&fnval=4048&fnver=0&fourk=1");
        }
    }

    /** Xiaohongshu page, mobile agent, and the original-image / original-video CDN hosts. */
    public static final class Xiaohongshu extends PlatformProfile {
        public final String home;
        public final String mobileAgent;
        public final String[] imageHosts;
        public final String[] videoHosts;

        public Xiaohongshu(int version, String label, String home, String mobileAgent,
                           String[] imageHosts, String[] videoHosts) {
            super(version, label);
            this.home = home;
            this.mobileAgent = mobileAgent;
            this.imageHosts = imageHosts;
            this.videoHosts = videoHosts;
        }

        public static Xiaohongshu current() {
            return new Xiaohongshu(1, "小红书-web", "https://www.xiaohongshu.com/",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
                new String[] {"https://sns-img-qc.xhscdn.com/", "https://sns-img-bd.xhscdn.com/",
                    "https://ci.xiaohongshu.com/"},
                new String[] {"https://sns-video-bd.xhscdn.com/", "https://sns-video-qc.xhscdn.com/"});
        }
    }
}
