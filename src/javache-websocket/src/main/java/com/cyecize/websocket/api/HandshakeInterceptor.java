package com.cyecize.websocket.api;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

import java.util.Map;

/**
 * Interceptor invoked before and after the RFC 6455 HTTP-to-WebSocket handshake upgrade.
 * Has full access to {@link HttpSoletRequest} (including {@code HttpSession}, cookies, headers,
 * and query parameters) to authenticate connections and populate {@link WebSocketSession#getAttributes()}.
 */
public interface HandshakeInterceptor {

    boolean beforeHandshake(HttpSoletRequest request,
                            HttpSoletResponse response,
                            WebSocketHandler wsHandler,
                            Map<String, Object> attributes) throws Exception;

    default void afterHandshake(HttpSoletRequest request,
                                HttpSoletResponse response,
                                WebSocketHandler wsHandler,
                                Exception exception) {
    }
}
