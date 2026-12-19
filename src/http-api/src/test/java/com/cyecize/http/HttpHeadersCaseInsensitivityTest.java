package com.cyecize.http;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HttpHeadersCaseInsensitivityTest {

    @Test
    void requestHeadersAreCaseInsensitive() {
        HttpRequest req = new HttpRequestImpl();
        req.addHeader("content-type", "application/json");
        req.addHeader("host", "bovecosmetics.com");
        req.addHeader("x-auth-token", "secret-123");
        req.addHeader("cookie", "JAVACHE_SESSION_ID=abc");

        assertEquals("application/json", req.getContentType());
        assertEquals("application/json", req.getHeader("Content-Type"));
        assertEquals("application/json", req.getHeader("CONTENT-TYPE"));
        assertEquals("bovecosmetics.com", req.getHost());
        assertEquals("secret-123", req.getHeader("X-Auth-Token"));
        assertEquals("JAVACHE_SESSION_ID=abc", req.getHeader("Cookie"));

        // Updating with different casing overwrites instead of creating duplicates
        req.addHeader("Content-Type", "text/plain");
        assertEquals("text/plain", req.getHeader("content-type"));
        assertEquals(4, req.getHeaders().size());
    }

    @Test
    void responseHeadersAreCaseInsensitiveWithoutDuplicates() {
        HttpResponse res = new HttpResponseImpl();
        res.addHeader("content-type", "application/json");
        res.addHeader("Content-Type", "application/json");

        assertEquals(1, res.getHeaders().size());
        String raw = res.getResponse();
        long ctCount = raw.lines().filter(l -> l.toLowerCase().startsWith("content-type:")).count();
        assertEquals(1, ctCount, "Response must not emit duplicate Content-Type headers");
    }
}
