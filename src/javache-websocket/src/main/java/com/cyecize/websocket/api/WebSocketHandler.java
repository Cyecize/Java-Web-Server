package com.cyecize.websocket.api;

public interface WebSocketHandler {

    default void afterConnectionEstablished(WebSocketSession session) throws Exception {
    }

    void handleMessage(WebSocketSession session, WebSocketMessage<?> message) throws Exception;

    default void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
    }

    default void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
    }
}
