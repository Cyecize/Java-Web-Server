package com.cyecize.websocket.api;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;

/**
 * Thread-safe WebSocket session representing a single upgraded RFC 6455 connection.
 */
public interface WebSocketSession {

    String getId();

    String getUri();

    String getPath();

    Map<String, String> getHeaders();

    Map<String, String> getQueryParameters();

    Map<String, Object> getAttributes();

    InetSocketAddress getRemoteAddress();

    boolean isOpen();

    void sendMessage(WebSocketMessage<?> message) throws IOException;

    default void sendText(String text) throws IOException {
        this.sendMessage(new TextMessage(text));
    }

    void sendPing(byte[] payload) throws IOException;

    void close() throws IOException;

    void close(CloseStatus status) throws IOException;
}
