package com.cyecize.javache.services;

import com.cyecize.javache.JavacheConfigValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class LoggingPercentCrashTest {

    @Test
    void loggingMessagesAndStackTracesContainingPercentSignNeverCrash(@TempDir Path tempDir) {
        JavacheConfigService cfg = new JavacheConfigService() {
            @Override public void addConfigParam(String p, Object v) {}
            @Override public void addConfigParam(JavacheConfigValue p, Object v) {}
            @Override public <T> T getConfigParam(String p, Class<T> t) { return null; }
            @Override public <T> T getConfigParam(JavacheConfigValue p, Class<T> t) { return null; }
            @Override public Object getConfigParam(JavacheConfigValue p) { return null; }
            @Override public String getConfigParamString(String p) { return ""; }
            @Override public String getConfigParamString(JavacheConfigValue p) {
                return p == JavacheConfigValue.JAVACHE_WORKING_DIRECTORY ? tempDir.toString() + "/" : "logs/";
            }
            @Override public Map<String, Object> getConfigParams() { return Map.of(); }
            @Override public List<String> getRequestHandlerPriority() { return List.of(); }
        };

        LoggingServiceImpl log = new LoggingServiceImpl(cfg);
        assertDoesNotThrow(() -> log.info("GET /search?q=100%20percent%25 HTTP/1.1"));
        assertDoesNotThrow(() -> log.error("Invalid URL encoding: %zz"));
        assertDoesNotThrow(() -> log.printStackTrace(new IllegalArgumentException("SQL LIKE '%admin%' failed")));
    }
}
