package com.cyecize.websocket.api;

public interface WebSocketMessage<T> {

    T getPayload();

    int getPayloadLength();

    default boolean isLast() {
        return true;
    }
}
