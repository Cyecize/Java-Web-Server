package com.cyecize.toyote.services;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpStatus;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.toyote.ToyoteConstants;
import com.cyecize.toyote.exceptions.CannotParseRequestException;
import com.cyecize.toyote.exceptions.RequestTooBigException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Http11ParserAndChunkedTest {

    private static final LoggingService NOOP_LOG = new LoggingService() {
        @Override public void info(Object m, Object... p) {}
        @Override public void warning(Object m, Object... p) {}
        @Override public void error(Object m, Object... p) {}
        @Override public void printStackTrace(Throwable t) {}
    };

    private static HttpRequestParserImpl createParser(Map<JavacheConfigValue, Object> overrides) {
        final Map<String, Object> cfgMap = new HashMap<>();
        cfgMap.put(JavacheConfigValue.SHOW_REQUEST_LOG.name(), false);
        cfgMap.put(JavacheConfigValue.MAX_REQUEST_SIZE.name(), 1024 * 1024);
        cfgMap.put(JavacheConfigValue.MAX_REQUEST_LINE_BYTES.name(), 8192);
        cfgMap.put(JavacheConfigValue.MAX_HEADER_BYTES.name(), 16384);
        cfgMap.put(JavacheConfigValue.MAX_HEADER_COUNT.name(), 100);
        cfgMap.put(JavacheConfigValue.HEADER_READ_TIMEOUT_MS.name(), 5000);
        overrides.forEach((k, v) -> cfgMap.put(k.name(), v));

        JavacheConfigService cfg = new JavacheConfigService() {
            @Override public void addConfigParam(String p, Object v) { cfgMap.put(p, v); }
            @Override public void addConfigParam(JavacheConfigValue p, Object v) { cfgMap.put(p.name(), v); }
            @Override @SuppressWarnings("unchecked") public <T> T getConfigParam(String p, Class<T> t) { return (T) cfgMap.get(p); }
            @Override @SuppressWarnings("unchecked") public <T> T getConfigParam(JavacheConfigValue p, Class<T> t) { return (T) cfgMap.get(p.name()); }
            @Override public Object getConfigParam(JavacheConfigValue p) { return cfgMap.get(p.name()); }
            @Override public String getConfigParamString(String p) { return String.valueOf(cfgMap.get(p)); }
            @Override public String getConfigParamString(JavacheConfigValue p) { return String.valueOf(cfgMap.get(p.name())); }
            @Override public List<String> getRequestHandlerPriority() { return List.of(); }
            @Override public Map<String, Object> getConfigParams() { return cfgMap; }
        };

        return new HttpRequestParserImpl(
                List.of(new FormDataParserDefaultImpl(NOOP_LOG, cfg), new FormDataParserMultipartImpl(NOOP_LOG, cfg)),
                NOOP_LOG,
                cfg
        );
    }

    private static ByteArrayInputStream bytes(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void rfc3986PathPreservesPlusWhileQueryDecodesPlusAndPreservesEqualsInCookies() {
        HttpRequestParserImpl parser = createParser(Map.of());
        String raw = "GET /files/C++/my%20doc.txt?q=a+b&token=abc==def HTTP/1.1\r\n"
                + "Host: localhost:8000\r\n"
                + "Origin: http://localhost:8000\r\n"
                + "Date: Mon, 01 Jan 2026 00:00:00 GMT\r\n"
                + "X-Compact:no-space\r\n"
                + "X-Empty:\r\n"
                + "X-Multi: one\r\n"
                + "X-Multi: two\r\n"
                + "Cookie: jwt=eyJhbGciOiJIUzI1NiJ9.a+b==;sid=12345\r\n"
                + "\r\n";

        HttpRequest req = parser.parseHttpRequest(bytes(raw), new RequestHandlerSharedData());

        assertEquals("GET", req.getMethod());
        assertEquals("HTTP/1.1", req.getProtocol());
        assertEquals("/files/C++/my doc.txt", req.getRequestURL());
        assertEquals("a b", req.getQueryParam("q"));
        assertEquals("abc==def", req.getQueryParam("token"));
        assertEquals("http://localhost:8000", req.getHeader("Origin"));
        assertEquals("Mon, 01 Jan 2026 00:00:00 GMT", req.getHeader("Date"));
        assertEquals("no-space", req.getHeader("x-compact"));
        assertEquals("", req.getHeader("x-empty"));
        assertEquals(List.of("one", "two"), req.getHeaderValues("X-Multi"));
        assertEquals("eyJhbGciOiJIUzI1NiJ9.a+b==", req.getCookie("jwt").getValue());
        assertEquals("12345", req.getCookie("sid").getValue());
    }

    @Test
    void chunkedTransferEncodingDecodesMultipleChunksWithExtensionsAndTrailers() {
        HttpRequestParserImpl parser = createParser(Map.of());
        String raw = "POST /api/items HTTP/1.1\r\n"
                + "Host: localhost\r\n"
                + "Content-Type: application/json; charset=UTF-8\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "\r\n"
                + "A;ext=1\r\n"
                + "{\"name\":\"a\r\n"
                + "B\r\n"
                + "bc=1&d=2\"}\n\r\n"
                + "0\r\n"
                + "X-Checksum: ignored\r\n"
                + "\r\n";

        HttpRequest req = parser.parseHttpRequest(bytes(raw), new RequestHandlerSharedData());

        assertEquals("{\"name\":\"abc=1&d=2\"}\n", req.getBodyParam(ToyoteConstants.RAW_BODY_PARAM_NAME));
        assertEquals(21L, req.getContentLengthLong());
        // JSON must NOT be split into bogus form parameters
        assertNull(req.getBodyParam("{\"name\""));
        assertNull(req.getBodyParam("d"));
    }

    @Test
    void chunkedExceedingMaxRequestSizeThrows413() {
        HttpRequestParserImpl parser = createParser(Map.of(JavacheConfigValue.MAX_REQUEST_SIZE, 10));
        String raw = "POST /upload HTTP/1.1\r\n"
                + "Host: localhost\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "\r\n"
                + "6\r\n"
                + "123456\r\n"
                + "6\r\n"
                + "789012\r\n"
                + "0\r\n"
                + "\r\n";

        assertThrows(RequestTooBigException.class,
                () -> parser.parseHttpRequest(bytes(raw), new RequestHandlerSharedData()));
    }

    @Test
    void requestSmugglingAndMalformedRequestsAreRejectedWithProperStatuses() {
        HttpRequestParserImpl parser = createParser(Map.of(
                JavacheConfigValue.MAX_REQUEST_LINE_BYTES, 40,
                JavacheConfigValue.MAX_HEADER_COUNT, 3
        ));

        // Transfer-Encoding + Content-Length together -> 400
        String teCl = "POST / HTTP/1.1\r\nHost: a\r\nTransfer-Encoding: chunked\r\nContent-Length: 5\r\n\r\n";
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(teCl), new RequestHandlerSharedData())).getStatus());

        // Conflicting Content-Length -> 400
        String dupCl = "POST / HTTP/1.1\r\nHost: a\r\nContent-Length: 5\r\nContent-Length: 10\r\n\r\n12345";
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(dupCl), new RequestHandlerSharedData())).getStatus());

        // Whitespace before colon -> 400
        String badHeader = "GET / HTTP/1.1\r\nHost : a\r\n\r\n";
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(badHeader), new RequestHandlerSharedData())).getStatus());

        // Missing Host on HTTP/1.1 -> 400
        String noHost = "GET / HTTP/1.1\r\nUser-Agent: test\r\n\r\n";
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(noHost), new RequestHandlerSharedData())).getStatus());

        // NUL byte in path -> 400
        String nulPath = "GET /foo%00bar HTTP/1.1\r\nHost: a\r\n\r\n";
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(nulPath), new RequestHandlerSharedData())).getStatus());

        // Oversized request line -> 414
        String longUri = "GET /" + "a".repeat(50) + " HTTP/1.1\r\nHost: a\r\n\r\n";
        assertEquals(HttpStatus.URI_TOO_LONG,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(longUri), new RequestHandlerSharedData())).getStatus());

        // Too many headers -> 431
        String manyHeaders = "GET / HTTP/1.1\r\nHost: a\r\nH1: 1\r\nH2: 2\r\nH3: 3\r\n\r\n";
        assertEquals(HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(manyHeaders), new RequestHandlerSharedData())).getStatus());

        // HTTP/2.0 -> 505
        String http2 = "GET / HTTP/2.0\r\nHost: a\r\n\r\n";
        assertEquals(HttpStatus.HTTP_VERSION_NOT_SUPPORTED,
                assertThrows(CannotParseRequestException.class,
                        () -> parser.parseHttpRequest(bytes(http2), new RequestHandlerSharedData())).getStatus());
    }

    @Test
    void slowlorisHeaderReadTimeoutReturns408() {
        HttpRequestParserImpl parser = createParser(Map.of(JavacheConfigValue.HEADER_READ_TIMEOUT_MS, 80));
        InputStream slowStream = new InputStream() {
            private final byte[] data = "GET / HTTP/1.1\r\nHost: a\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
            private int idx = 0;

            @Override
            public int read() throws IOException {
                if (idx >= data.length) {
                    return -1;
                }
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return data[idx++];
            }
        };

        CannotParseRequestException ex = assertThrows(CannotParseRequestException.class,
                () -> parser.parseHttpRequest(slowStream, new RequestHandlerSharedData()));
        assertEquals(HttpStatus.REQUEST_TIMEOUT, ex.getStatus());
    }

    @Test
    void noContentLengthDoesNotConsumeNextPipelinedRequest() {
        HttpRequestParserImpl parser = createParser(Map.of());
        String twoRequests = "GET /first HTTP/1.1\r\nHost: localhost\r\n\r\n"
                + "GET /second HTTP/1.1\r\nHost: localhost\r\n\r\n";
        java.io.BufferedInputStream bis = new java.io.BufferedInputStream(bytes(twoRequests));

        HttpRequest first = parser.parseHttpRequest(bis, new RequestHandlerSharedData());
        HttpRequest second = parser.parseHttpRequest(bis, new RequestHandlerSharedData());

        assertEquals("/first", first.getRequestURL());
        assertEquals(0, first.getContentLength());
        assertEquals("/second", second.getRequestURL());
    }

    @Test
    void dotSegmentsAreCanonicalizedAndRootEscapeIsRejected() {
        HttpRequestParserImpl parser = createParser(Map.of());

        HttpRequest dotSelf = parser.parseHttpRequest(
                bytes("GET /./admin/secret.html HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                new RequestHandlerSharedData());
        assertEquals("/admin/secret.html", dotSelf.getRequestURL());

        HttpRequest dotParent = parser.parseHttpRequest(
                bytes("GET /public/../admin/secret.html HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                new RequestHandlerSharedData());
        assertEquals("/admin/secret.html", dotParent.getRequestURL());

        HttpRequest percentDot = parser.parseHttpRequest(
                bytes("GET /public/%2e%2e/META-INF/MANIFEST.MF HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                new RequestHandlerSharedData());
        assertEquals("/META-INF/MANIFEST.MF", percentDot.getRequestURL());

        HttpRequest trailingDir = parser.parseHttpRequest(
                bytes("GET /app/./sub/ HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                new RequestHandlerSharedData());
        assertEquals("/app/sub/", trailingDir.getRequestURL());

        CannotParseRequestException escapeEx = assertThrows(CannotParseRequestException.class,
                () -> parser.parseHttpRequest(
                        bytes("GET /../application.properties HTTP/1.1\r\nHost: localhost\r\n\r\n"),
                        new RequestHandlerSharedData()));
        assertEquals(HttpStatus.BAD_REQUEST, escapeEx.getStatus());
    }

    @Test
    void fixedLengthBodyReadsIncrementallyWithoutPreAllocatingDeclaredContentLength() {
        HttpRequestParserImpl parser = createParser(Map.of(JavacheConfigValue.MAX_REQUEST_SIZE, 50L * 1024 * 1024));

        // Declares 50 MB but sends 0 body bytes -> must fail cleanly with 400 without allocating 50 MB
        String truncated = "POST /upload HTTP/1.1\r\nHost: localhost\r\nContent-Length: 52428800\r\n\r\n";
        CannotParseRequestException eofEx = assertThrows(CannotParseRequestException.class,
                () -> parser.parseHttpRequest(bytes(truncated), new RequestHandlerSharedData()));
        assertEquals(HttpStatus.BAD_REQUEST, eofEx.getStatus());

        // Legitimate >8KB multi-chunk fixed-length body reads completely and accurately
        String payload = "k=" + "x".repeat(20_000);
        String valid = "POST /submit HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: "
                + payload.length() + "\r\n\r\n" + payload;
        HttpRequest req = parser.parseHttpRequest(bytes(valid), new RequestHandlerSharedData());
        assertEquals(payload.length(), req.getContentLength());
        assertEquals("x".repeat(20_000), req.getBodyParameters().get("k"));
    }
}
