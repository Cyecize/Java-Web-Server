package com.cyecize.websocket.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Fluent builder configuring a registered {@link WebSocketHandler}, its URL paths,
 * {@link HandshakeInterceptor}s, allowed origins (same-origin by default for CSWSH protection),
 * and maximum message size.
 */
public class WebSocketHandlerRegistration {

    public static final int DEFAULT_MAX_MESSAGE_SIZE = 1024 * 1024; // 1 MB

    private final WebSocketHandler handler;
    private final List<String> paths;
    private final List<HandshakeInterceptor> interceptors = new ArrayList<>();
    private final Set<String> allowedOrigins = new LinkedHashSet<>();
    private int maxMessageSize = DEFAULT_MAX_MESSAGE_SIZE;

    public WebSocketHandlerRegistration(WebSocketHandler handler, String... paths) {
        this.handler = Objects.requireNonNull(handler, "WebSocketHandler must not be null.");
        if (paths == null || paths.length == 0) {
            throw new IllegalArgumentException("At least one WebSocket path must be specified.");
        }
        this.paths = new ArrayList<>(Arrays.asList(paths));
    }

    public WebSocketHandlerRegistration addInterceptors(HandshakeInterceptor... interceptors) {
        if (interceptors != null) {
            for (HandshakeInterceptor interceptor : interceptors) {
                if (interceptor != null) {
                    this.interceptors.add(interceptor);
                }
            }
        }
        return this;
    }

    public WebSocketHandlerRegistration setAllowedOrigins(String... origins) {
        this.allowedOrigins.clear();
        if (origins != null) {
            for (String origin : origins) {
                if (origin != null && !origin.isBlank()) {
                    this.allowedOrigins.add(origin.trim());
                }
            }
        }
        return this;
    }

    public WebSocketHandlerRegistration setMaxMessageSize(int maxMessageSizeBytes) {
        if (maxMessageSizeBytes <= 0) {
            throw new IllegalArgumentException("maxMessageSize must be positive.");
        }
        this.maxMessageSize = maxMessageSizeBytes;
        return this;
    }

    public WebSocketHandler getHandler() {
        return this.handler;
    }

    public List<String> getPaths() {
        return Collections.unmodifiableList(this.paths);
    }

    public List<HandshakeInterceptor> getInterceptors() {
        return Collections.unmodifiableList(this.interceptors);
    }

    public Set<String> getAllowedOrigins() {
        return Collections.unmodifiableSet(this.allowedOrigins);
    }

    public int getMaxMessageSize() {
        return this.maxMessageSize;
    }
}
