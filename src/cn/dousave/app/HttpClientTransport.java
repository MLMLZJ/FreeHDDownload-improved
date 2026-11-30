package cn.dousave.app;

import java.util.HashMap;

/** Production {@link VideoResolver.Transport}: the real network client with its cookie jar. */
public final class HttpClientTransport implements VideoResolver.Transport {
    private final HttpClient http = new HttpClient();

    @Override
    public HttpClient.Response request(String url, String method, String body, String referer,
                                       HashMap<String, String> headers) throws Exception {
        return http.request(url, method, body, referer, headers);
    }

    @Override
    public HttpClient.Response get(String url, String referer) throws Exception {
        return http.get(url, referer);
    }

    @Override
    public String cookie(String url) {
        return http.cookie(url);
    }
}
