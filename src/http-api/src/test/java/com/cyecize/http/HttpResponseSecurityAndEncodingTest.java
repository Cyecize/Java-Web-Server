package com.cyecize.http;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class HttpResponseSecurityAndEncodingTest {

    @Test
    void crlfInjectionInHeadersAndCookiesIsRejected() {
        HttpResponseImpl res = new HttpResponseImpl();
        assertThrows(IllegalArgumentException.class, () -> res.addHeader("Location", "/home\r\nSet-Cookie: evil=1"));
        assertThrows(IllegalArgumentException.class, () -> res.addHeader("X-Bad\nName", "val"));
        assertThrows(IllegalArgumentException.class, () -> res.addHeader("Bad:Name", "val"));
        assertThrows(IllegalArgumentException.class, () -> new HttpCookieImpl("sid", "abc\r\nX-Injected: 1"));
        assertThrows(IllegalArgumentException.class, () -> {
            HttpCookieImpl c = new HttpCookieImpl("sid", "abc");
            c.setPath("/\r\nEvil: 1");
        });

        // Cookie attribute injection via ';' and invalid cookie name tokens must be rejected
        assertThrows(IllegalArgumentException.class, () -> new HttpCookieImpl("sid;evil", "abc"));
        assertThrows(IllegalArgumentException.class, () -> new HttpCookieImpl("bad name", "abc"));
        assertThrows(IllegalArgumentException.class, () -> new HttpCookieImpl("sid", "abc; Path=/admin; Secure"));
        assertThrows(IllegalArgumentException.class, () -> {
            HttpCookieImpl c = new HttpCookieImpl("sid", "abc");
            c.setPath("/; HttpOnly");
        });
        assertThrows(IllegalArgumentException.class, () -> {
            HttpCookieImpl c = new HttpCookieImpl("sid", "abc");
            c.setSameSite("Lax; Domain=evil.com");
        });

        // Direct mutation of getHeaders() map still cannot bypass wire-level CRLF validation
        HttpResponseImpl directMutated = new HttpResponseImpl();
        directMutated.getHeaders().put("X-Custom", "ok\r\nSet-Cookie: injected=1");
        assertThrows(IllegalArgumentException.class, directMutated::getHeaderString);
    }

    @Test
    void binaryContentTypeIsNotCorruptedWithCharsetWhileTextAndJsonGetUtf8() {
        HttpResponseImpl png = new HttpResponseImpl();
        png.addHeader("Content-Type", "image/png");
        assertTrue(png.getHeaderString().contains("Content-Type: image/png\r\n"));
        assertFalse(png.getHeaderString().contains("charset"), "Binary MIME must not get charset appended");

        HttpResponseImpl pdf = new HttpResponseImpl();
        pdf.addHeader("Content-Type", "application/pdf");
        assertTrue(pdf.getHeaderString().contains("Content-Type: application/pdf\r\n"));

        HttpResponseImpl json = new HttpResponseImpl();
        json.addHeader("Content-Type", "application/json");
        assertTrue(json.getHeaderString().contains("Content-Type: application/json; charset=UTF-8\r\n"));
    }

    @Test
    void cookieRfcStringEmitsSecurityAttributesAndRfc1123Expires() {
        HttpCookieImpl cookie = new HttpCookieImpl("JAVACHE_SESSION_ID", "token123");
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setSameSite("Lax");
        cookie.setMaxAge(3600L);
        cookie.setExpires(Instant.EPOCH);

        String rfc = cookie.toRFCString();
        assertTrue(rfc.contains("JAVACHE_SESSION_ID=token123"));
        assertTrue(rfc.contains("; Path=/"));
        assertTrue(rfc.contains("; Max-Age=3600"));
        assertTrue(rfc.contains("; Expires=Thu, 1 Jan 1970 00:00:00 GMT"));
        assertTrue(rfc.contains("; HttpOnly"));
        assertTrue(rfc.contains("; Secure"));
        assertTrue(rfc.contains("; SameSite=Lax"));
    }
}
