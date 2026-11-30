package cn.dousave.app;

import java.util.HashMap;
import org.json.JSONObject;

/**
 * Offline checks for the versioned adapter profiles (P4): the version reaches the result and
 * the failure message, and a custom profile actually changes the endpoints the platform calls.
 */
public final class ProfileTest {
    public static void main(String[] arguments) throws Exception {
        VideoInfo parsed = new VideoResolver("", new BiliStub()).resolve("https://www.bilibili.com/video/BV1xx411c7mD");
        check(parsed.profile.equals("B站-web v1"), "Result records the adapter profile version");
        check(PlatformProfile.Bilibili.current().toString().equals("B站-web v1"),
            "Bilibili profile string is stable and readable");
        check(PlatformProfile.Douyin.current().version == 1 && PlatformProfile.Xiaohongshu.current().version == 1,
            "Shipped profiles carry an explicit version");

        // A failing platform must name the profile so a maintainer knows which adapter broke.
        Platform broken = new Platform() {
            public String name() {
                return "B站";
            }

            public boolean matches(String url) {
                return true;
            }

            public VideoInfo resolve(String url, ResolveContext context) throws Exception {
                throw new Exception("接口改版");
            }

            public PlatformProfile profile() {
                return PlatformProfile.Bilibili.current();
            }
        };
        boolean named = false;
        try {
            new VideoResolver("", new HttpClientTransport(), java.util.Collections.singletonList(broken))
                .resolve("https://www.bilibili.com/video/BV1xx411c7mD");
        } catch (Exception expected) {
            named = expected.getMessage().contains("B站-web v1");
        }
        check(named, "Parse failure names the adapter profile version");

        // A custom profile must actually drive the endpoints, not just decorate the result.
        EndpointStub custom = new EndpointStub();
        PlatformProfile.Bilibili alt = new PlatformProfile.Bilibili(7, "B站-web", "https://alt.invalid/",
            "https://alt.invalid/nav", "https://alt.invalid/view", "https://alt.invalid/playurl",
            "&qn=80&fnval=0");
        new BilibiliPlatform(alt).resolve("https://www.bilibili.com/video/BV1xx411c7mD",
            new ResolveContext(custom, ""));
        check(custom.lastView.startsWith("https://alt.invalid/view"),
            "Custom profile changes the metadata endpoint");
        check(custom.lastPlayUrl.contains("qn=80") && custom.lastPlayUrl.startsWith("https://alt.invalid/playurl"),
            "Custom profile changes the playurl endpoint and quality parameters");
        check(new BilibiliPlatform(alt).profile().version == 7, "Platform reports its injected profile");
        System.out.println("Profile checks passed.");
    }

    /** Minimal Bilibili replies so a profile can be exercised without the network. */
    private static class BiliStub implements VideoResolver.Transport {
        public HttpClient.Response request(String url, String method, String body, String referer,
                                           HashMap<String, String> headers) {
            HttpClient.Response response = new HttpClient.Response();
            response.code = 200;
            if (url.contains("/view")) {
                response.body = "{\"code\":0,\"data\":{\"bvid\":\"BV1xx411c7mD\",\"title\":\"T\",\"desc\":\"\",\"pic\":\"\","
                    + "\"owner\":{\"name\":\"O\"},\"videos\":1,\"pages\":[{\"page\":1,\"part\":\"P\",\"cid\":1,\"duration\":5}]}}";
            } else if (url.contains("/playurl")) {
                response.body = "{\"code\":0,\"data\":{\"dash\":{\"video\":[{\"codecs\":\"avc1\",\"width\":1920,"
                    + "\"height\":1080,\"base_url\":\"https://example.invalid/v.m4s\"}],\"audio\":[{\"mime_type\":"
                    + "\"audio/mp4\",\"bandwidth\":128000,\"base_url\":\"https://example.invalid/a.m4s\"}]}}}";
            } else {
                response.body = "{\"code\":0,\"data\":{}}";
            }
            return response;
        }
    }

    private static final class EndpointStub extends BiliStub {
        String lastView = "";
        String lastPlayUrl = "";

        @Override
        public HttpClient.Response request(String url, String method, String body, String referer,
                                           HashMap<String, String> headers) {
            if (url.contains("/view")) {
                lastView = url;
            }
            if (url.contains("/playurl")) {
                lastPlayUrl = url;
            }
            return super.request(url, method, body, referer, headers);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
