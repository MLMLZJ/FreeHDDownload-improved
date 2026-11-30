package cn.dousave.app;

import java.util.HashMap;

/**
 * Context handed to a {@link Platform} so a platform implementation never constructs its own
 * network client or reads global state. Injecting it is what makes the orchestration testable
 * offline (see {@code OrchestrationTest}).
 */
public final class ResolveContext {
    public final VideoResolver.Transport http;
    /** Already reduced to the cookies Bilibili needs, like the original constructor did. */
    public final String biliCookie;

    public ResolveContext(VideoResolver.Transport http, String biliCookie) {
        this.http = http;
        this.biliCookie = BiliLogin.sessionCookie(biliCookie);
    }

    public VideoInfo resolve(String text) throws Exception {
        return new VideoResolver("", http).resolve(text);
    }
}
