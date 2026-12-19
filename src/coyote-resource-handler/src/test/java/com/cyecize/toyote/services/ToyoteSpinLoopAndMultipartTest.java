package com.cyecize.toyote.services;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpStatus;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.toyote.exceptions.CannotParseRequestException;
import com.cyecize.toyote.exceptions.RequestTooBigException;
import com.cyecize.toyote.handlers.ToyoteRequestHandler;
import com.cyecize.toyote.utils.MultipartUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ToyoteSpinLoopAndMultipartTest {

    private static final LoggingService NOOP_LOG = new LoggingService() {
        @Override public void info(Object msg, Object... params) {}
        @Override public void warning(Object msg, Object... params) {}
        @Override public void error(Object msg, Object... params) {}
        @Override public void printStackTrace(Throwable throwable) {}
    };

    private static final JavacheConfigService STUB_CFG = new JavacheConfigService() {
        @Override public void addConfigParam(String p, Object v) {}
        @Override public void addConfigParam(JavacheConfigValue p, Object v) {}
        @SuppressWarnings("unchecked")
        @Override public <T> T getConfigParam(String p, Class<T> t) { return (T) Boolean.FALSE; }
        @SuppressWarnings("unchecked")
        @Override public <T> T getConfigParam(JavacheConfigValue p, Class<T> t) { return (T) Boolean.FALSE; }
        @Override public Object getConfigParam(JavacheConfigValue p) { return Boolean.FALSE; }
        @Override public String getConfigParamString(String p) { return ""; }
        @Override public String getConfigParamString(JavacheConfigValue p) { return ""; }
        @Override public Map<String, Object> getConfigParams() { return Map.of(); }
        @Override public List<String> getRequestHandlerPriority() { return List.of(); }
    };

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void truncatedOversizedRequestDoesNotInfiniteLoop() throws Exception {
        ToyoteRequestHandler handler = new ToyoteRequestHandler(
                (is, sd) -> { throw new RequestTooBigException("Too big", 10_000_000); },
                new ErrorHandlingService() {
                    @Override
                    public boolean handleRequestTooBig(OutputStream os, RequestTooBigException ex, HttpResponse r) {
                        return true;
                    }
                    @Override
                    public boolean handleException(OutputStream os, Throwable ex, HttpResponse r) {
                        return true;
                    }
                    @Override
                    public boolean handleException(OutputStream os, Throwable ex, HttpResponse r, HttpStatus s) {
                        return true;
                    }
                }
        );

        // Stream hits immediate EOF despite Content-Length 10MB — previously hung forever at 100% CPU!
        boolean handled = handler.handleRequest(
                new ByteArrayInputStream(new byte[0]),
                new ByteArrayOutputStream(),
                new RequestHandlerSharedData()
        );
        assertTrue(handled);
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void truncatedMultipartUploadExitsCleanlyInsteadOfInfiniteLoop() {
        FormDataParserMultipartImpl parser = new FormDataParserMultipartImpl(NOOP_LOG, STUB_CFG);
        HttpRequest req = new HttpRequestImpl();
        req.addHeader("Content-Type", "multipart/form-data; boundary=----abc");
        req.setContentLength(5000);

        // Only 10 bytes arrive before EOF — must fail fast instead of spinning at 100% CPU!
        InputStream truncated = new ByteArrayInputStream("------abc\r".getBytes(StandardCharsets.UTF_8));
        assertThrows(CannotParseRequestException.class, () -> parser.parseBodyParams(truncated, req));
    }

    @Test
    void validMultipartUploadParsesFieldsAndFilesAndHandlesEqualsInFilename() {
        String boundary = "----TestBoundary";
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n"
                + "hello world\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"a=b.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n"
                + "file-bytes\r\n"
                + "--" + boundary + "--\r\n";

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        FormDataParserMultipartImpl parser = new FormDataParserMultipartImpl(NOOP_LOG, STUB_CFG);
        HttpRequest req = new HttpRequestImpl();
        req.addHeader("Content-Type", "multipart/form-data; boundary=" + boundary);
        req.setContentLength(bytes.length);

        parser.parseBodyParams(new ByteArrayInputStream(bytes), req);

        assertEquals("hello world", req.getBodyParam("title"));
        assertEquals(1, req.getMultipartFiles().size());
        assertEquals("a=b.txt", req.getMultipartFiles().get(0).getFileName());
        assertEquals("file-bytes", new String(req.getMultipartFiles().get(0).getBytes(), StandardCharsets.UTF_8));

        Map<String, String> parsed = MultipartUtils.parseContentDispositionString("form-data;name=raw;filename=\"x=y.pdf\"");
        assertEquals("raw", parsed.get("name"));
        assertEquals("x=y.pdf", parsed.get("filename"));
    }
}
