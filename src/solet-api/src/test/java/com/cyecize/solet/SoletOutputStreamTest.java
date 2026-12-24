package com.cyecize.solet;

import com.cyecize.http.HttpCookieImpl;
import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpStatus;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SoletOutputStreamTest {

    @Test
    void streamingCommitsSessionCookieHookBeforeHeadersAndUsesChunkedEncoding() throws IOException {
        AtomicBoolean underlyingClosed = new AtomicBoolean(false);
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream() {
            @Override
            public void close() throws IOException {
                underlyingClosed.set(true);
                super.close();
            }
        };

        HttpRequestImpl req = new HttpRequestImpl();
        req.setMethod("GET");
        req.setProtocol("HTTP/1.1");

        HttpResponseImpl baseResp = new HttpResponseImpl();
        HttpSoletResponseImpl resp = new HttpSoletResponseImpl(baseResp, rawOut, req);
        resp.setStatusCode(HttpStatus.OK);
        resp.addHeader("Content-Type", "text/plain");

        SoletOutputStream sos = resp.getOutputStream();
        assertInstanceOf(OutputStream.class, sos);
        sos.addBeforeHeadersCommit(() -> resp.addCookie(new HttpCookieImpl("JAVACHE_SESSION_ID", "sid-xyz")));

        sos.write("Hello ".getBytes(StandardCharsets.UTF_8));
        sos.write("World".getBytes(StandardCharsets.UTF_8));
        sos.close();

        assertFalse(underlyingClosed.get(), "Closing SoletOutputStream must not close underlying Keep-Alive socket stream");
        assertTrue(sos.isChunked());

        String wire = rawOut.toString(StandardCharsets.ISO_8859_1);
        assertTrue(wire.contains("Set-Cookie: JAVACHE_SESSION_ID=sid-xyz"), "Session cookie hook must run before headers commit");
        assertTrue(wire.contains("Transfer-Encoding: chunked\r\n"));
        assertTrue(wire.endsWith("\r\n\r\n6\r\nHello \r\n5\r\nWorld\r\n0\r\n\r\n"));
    }

    @Test
    void headRequestSuppressesBodyWhileKeepingContentLength() throws IOException {
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        HttpRequestImpl req = new HttpRequestImpl();
        req.setMethod("HEAD");
        req.setProtocol("HTTP/1.1");

        HttpSoletResponseImpl resp = new HttpSoletResponseImpl(new HttpResponseImpl(), rawOut, req);
        resp.setStatusCode(HttpStatus.OK);
        resp.setContent("secret body");
        resp.getOutputStream().write();

        String wire = rawOut.toString(StandardCharsets.ISO_8859_1);
        assertTrue(wire.contains("Content-Length: 11\r\n"));
        assertTrue(wire.endsWith("\r\n\r\n"), "HEAD response must not emit body bytes");
        assertFalse(wire.contains("secret body"));
    }

    @Test
    void bufferedEmptyResponseEmitsZeroContentLength() throws IOException {
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        HttpSoletResponseImpl resp = new HttpSoletResponseImpl(new HttpResponseImpl(), rawOut);
        resp.setStatusCode(HttpStatus.OK);
        resp.getOutputStream().write();

        String wire = rawOut.toString(StandardCharsets.ISO_8859_1);
        assertTrue(wire.contains("Content-Length: 0\r\n"));
    }

    @Test
    void sendRedirectUsesPlainTextEmptyBodyAndSetsLocationHeader() throws IOException {
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        HttpSoletResponseImpl resp = new HttpSoletResponseImpl(new HttpResponseImpl(), rawOut);
        resp.sendRedirect("/login?next=<script>");
        resp.getOutputStream().write();

        String wire = rawOut.toString(StandardCharsets.ISO_8859_1);
        assertTrue(wire.startsWith("HTTP/1.1 303 See Other\r\n"));
        assertTrue(wire.contains("Location: /login?next=<script>\r\n"));
        assertTrue(wire.contains("Content-Type: text/plain; charset=UTF-8\r\n"));
        assertTrue(wire.contains("Content-Length: 0\r\n"));
        assertTrue(wire.endsWith("\r\n\r\n"), "Redirect body must be empty so raw Location is never reflected as HTML");
    }
}
