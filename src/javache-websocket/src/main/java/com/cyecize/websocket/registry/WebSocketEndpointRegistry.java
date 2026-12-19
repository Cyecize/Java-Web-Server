package com.cyecize.websocket.registry;

import com.cyecize.solet.SoletConfig;
import com.cyecize.websocket.api.HandshakeInterceptor;
import com.cyecize.websocket.api.WebSocketHandler;
import com.cyecize.websocket.api.WebSocketHandlerRegistration;
import com.cyecize.websocket.api.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Thread-safe registry shared across the Javache server and hosted applications for matching
 * incoming WebSocket upgrade paths to registered handlers and tracking active sessions for
 * graceful shutdown.
 */
public final class WebSocketEndpointRegistry {

    private static final CopyOnWriteArrayList<WebSocketEndpoint> ENDPOINTS = new CopyOnWriteArrayList<>();

    private static final Set<WebSocketSession> ACTIVE_SESSIONS = ConcurrentHashMap.newKeySet();

    private WebSocketEndpointRegistry() {
    }

    public static List<WebSocketEndpoint> register(WebSocketHandlerRegistration registration,
                                                   String contextPath,
                                                   SoletConfig soletConfig) {
        final String cleanPrefix = normalizeContextPath(contextPath);
        final List<WebSocketEndpoint> added = new ArrayList<>();
        for (String rawPath : registration.getPaths()) {
            final String fullPath = normalizePath(cleanPrefix + normalizePath(rawPath));
            final WebSocketEndpoint endpoint = new WebSocketEndpoint(
                    fullPath,
                    compilePathPattern(fullPath),
                    cleanPrefix,
                    soletConfig,
                    registration.getHandler(),
                    registration.getInterceptors(),
                    registration.getAllowedOrigins(),
                    registration.getMaxMessageSize()
            );
            ENDPOINTS.add(endpoint);
            added.add(endpoint);
        }
        return added;
    }

    public static void unregisterAll(List<WebSocketEndpoint> endpoints) {
        if (endpoints != null) {
            ENDPOINTS.removeAll(endpoints);
        }
    }

    public static WebSocketEndpoint match(String requestPath) {
        if (requestPath == null) {
            return null;
        }
        final String normalized = normalizePath(requestPath);
        for (WebSocketEndpoint endpoint : ENDPOINTS) {
            if (endpoint.matches(normalized)) {
                return endpoint;
            }
        }
        return null;
    }

    public static void addActiveSession(WebSocketSession session) {
        if (session != null) {
            ACTIVE_SESSIONS.add(session);
        }
    }

    public static void removeActiveSession(WebSocketSession session) {
        if (session != null) {
            ACTIVE_SESSIONS.remove(session);
        }
    }

    public static void closeAllActiveSessions() {
        for (WebSocketSession session : ACTIVE_SESSIONS) {
            try {
                session.close(com.cyecize.websocket.api.CloseStatus.GOING_AWAY);
            } catch (IOException ignored) {
            }
        }
        ACTIVE_SESSIONS.clear();
    }

    public static List<WebSocketEndpoint> getEndpoints() {
        return Collections.unmodifiableList(ENDPOINTS);
    }

    public static void clear() {
        ENDPOINTS.clear();
    }

    private static Pattern compilePathPattern(String path) {
        // Supports exact paths, {var} single-segment placeholders, and {*wildcard}
        final StringBuilder regex = new StringBuilder("^");
        int i = 0;
        while (i < path.length()) {
            final char c = path.charAt(i);
            if (c == '{') {
                final int close = path.indexOf('}', i + 1);
                if (close > i + 1) {
                    final String token = path.substring(i + 1, close);
                    if (token.startsWith("*")) {
                        regex.append(".*");
                    } else {
                        regex.append("[^/]+");
                    }
                    i = close + 1;
                    continue;
                }
            }
            if ("\\.^$|?*+()[]{}".indexOf(c) >= 0) {
                regex.append('\\');
            }
            regex.append(c);
            i++;
        }
        if (path.endsWith("/")) {
            regex.append("?");
        } else {
            regex.append("/?");
        }
        regex.append("$");
        return Pattern.compile(regex.toString());
    }

    private static String normalizeContextPath(String ctx) {
        if (ctx == null || ctx.isBlank() || "/".equals(ctx.trim())) {
            return "";
        }
        String clean = ctx.trim();
        if (!clean.startsWith("/")) {
            clean = "/" + clean;
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        String clean = path.trim().replace('\\', '/').replaceAll("/{2,}", "/");
        if (!clean.startsWith("/")) {
            clean = "/" + clean;
        }
        if (clean.length() > 1 && clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    public static final class WebSocketEndpoint {
        private final String path;
        private final Pattern pattern;
        private final String contextPath;
        private final SoletConfig soletConfig;
        private final WebSocketHandler handler;
        private final List<HandshakeInterceptor> interceptors;
        private final Set<String> allowedOrigins;
        private final int maxMessageSize;

        public WebSocketEndpoint(String path,
                                 Pattern pattern,
                                 String contextPath,
                                 SoletConfig soletConfig,
                                 WebSocketHandler handler,
                                 List<HandshakeInterceptor> interceptors,
                                 Set<String> allowedOrigins,
                                 int maxMessageSize) {
            this.path = path;
            this.pattern = pattern;
            this.contextPath = contextPath;
            this.soletConfig = soletConfig;
            this.handler = handler;
            this.interceptors = interceptors;
            this.allowedOrigins = allowedOrigins;
            this.maxMessageSize = maxMessageSize;
        }

        public boolean matches(String normalizedPath) {
            return this.pattern.matcher(normalizedPath).matches();
        }

        public String getPath() {
            return this.path;
        }

        public String getContextPath() {
            return this.contextPath;
        }

        public SoletConfig getSoletConfig() {
            return this.soletConfig;
        }

        public WebSocketHandler getHandler() {
            return this.handler;
        }

        public List<HandshakeInterceptor> getInterceptors() {
            return this.interceptors;
        }

        public Set<String> getAllowedOrigins() {
            return this.allowedOrigins;
        }

        public int getMaxMessageSize() {
            return this.maxMessageSize;
        }
    }
}
