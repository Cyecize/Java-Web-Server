package com.cyecize.websocket.api;

public abstract class AbstractWebSocketHandler implements WebSocketHandler {

    @Override
    public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) throws Exception {
        if (message instanceof TextMessage textMessage) {
            this.handleTextMessage(session, textMessage);
        } else if (message instanceof BinaryMessage binaryMessage) {
            this.handleBinaryMessage(session, binaryMessage);
        } else if (message instanceof PongMessage pongMessage) {
            this.handlePongMessage(session, pongMessage);
        } else {
            throw new IllegalStateException("Unexpected WebSocket message type: " + message);
        }
    }

    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
    }

    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) throws Exception {
    }

    protected void handlePongMessage(WebSocketSession session, PongMessage message) throws Exception {
    }
}
