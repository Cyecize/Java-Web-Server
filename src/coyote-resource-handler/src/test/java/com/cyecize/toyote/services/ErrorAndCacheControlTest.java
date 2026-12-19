package com.cyecize.toyote.services;

import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.toyote.exceptions.RequestTooBigException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ErrorAndCacheControlTest {

    private static JavacheConfigService mapConfig(Map<String, Object> map) {
        return new JavacheConfigService() {
            @Override public void addConfigParam(String p, Object v) { map.put(p, v); }
            @Override public void addConfigParam(JavacheConfigValue p, Object v) { map.put(p.name(), v); }
            @SuppressWarnings("unchecked")
            @Override public <T> T getConfigParam(String p, Class<T> t) { return (T) map.get(p); }
            @SuppressWarnings("unchecked")
            @Override public <T> T getConfigParam(JavacheConfigValue p, Class<T> t) { return (T) map.get(p.name()); }
            @Override public Object getConfigParam(JavacheConfigValue p) { return map.get(p.name()); }
            @Override public String getConfigParamString(String p) { return String.valueOf(map.getOrDefault(p, "")); }
            @Override public String getConfigParamString(JavacheConfigValue p) { return getConfigParamString(p.name()); }
            @Override public Map<String, Object> getConfigParams() { return map; }
            @Override public List<String> getRequestHandlerPriority() { return List.of(); }
        };
    }

    @Test
    void printExceptionsFalseStillWritesSafeErrorAndReturnsTrueAnd413OnTooBig() throws Exception {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(JavacheConfigValue.JAVACHE_PRINT_EXCEPTIONS.name(), false);
        ErrorHandlingServiceImpl errors = new ErrorHandlingServiceImpl(mapConfig(cfg));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean handled = errors.handleException(out, new RuntimeException("db-secret-msg"), new HttpResponseImpl(), HttpStatus.BAD_REQUEST);
        assertTrue(handled, "Must return true so pipeline stops instead of cascading into NPE");
        String resp = out.toString(StandardCharsets.UTF_8);
        assertTrue(resp.startsWith("HTTP/1.1 400 Bad Request"));
        assertFalse(resp.contains("db-secret-msg"), "Must not leak exception details when JAVACHE_PRINT_EXCEPTIONS=false");

        ByteArrayOutputStream out413 = new ByteArrayOutputStream();
        errors.handleRequestTooBig(out413, new RequestTooBigException("Too big", 999999), new HttpResponseImpl());
        assertTrue(out413.toString(StandardCharsets.UTF_8).startsWith("HTTP/1.1 413 Payload Too Large"));
    }

    @Test
    void clientCacheControlHeaderDoesNotPoisonServerResponse() {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(JavacheConfigValue.ENABLE_RESOURCE_CACHING.name(), true);
        cfg.put(JavacheConfigValue.RESOURCE_CACHING_EXPRESSION.name(), "text/css @ max-age=3600");

        CacheControlServiceImpl cache = new CacheControlServiceImpl(mapConfig(cfg));
        cache.init();

        HttpRequestImpl req = new HttpRequestImpl();
        req.addHeader("Cache-Control", "public, max-age=99999999"); // attacker header
        HttpResponseImpl res = new HttpResponseImpl();

        cache.addCachingHeader(req, res, "text/css");
        assertEquals("max-age=3600", res.getHeaders().get("Cache-Control"));

        // Unconfigured MIME type must NOT copy client Cache-Control either
        HttpResponseImpl res2 = new HttpResponseImpl();
        cache.addCachingHeader(req, res2, "text/html");
        assertNull(res2.getHeaders().get("Cache-Control"));
    }
}
