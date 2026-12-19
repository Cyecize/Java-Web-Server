package com.cyecize.websocket.api;

/**
 * Callback interface implemented by configuration classes when {@code @EnableWebSocket} is active.
 */
public interface WebSocketConfigurer {
    void registerWebSocketHandlers(WebSocketHandlerRegistry registry);
}
