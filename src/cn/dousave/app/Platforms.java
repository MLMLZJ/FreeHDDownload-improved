package cn.dousave.app;

import java.util.Arrays;
import java.util.List;

/** The platform registry. Dispatch order matches the previous if/else chain. */
public final class Platforms {
    private Platforms() {}

    public static List<Platform> all() {
        return Arrays.asList(new DouyinPlatform(), new XiaohongshuPlatform(), new BilibiliPlatform());
    }

    public static Platform forUrl(String url) {
        for (Platform platform : all()) {
            if (platform.matches(url)) {
                return platform;
            }
        }
        throw new IllegalArgumentException("请粘贴抖音、小红书或B站的完整分享链接");
    }
}
