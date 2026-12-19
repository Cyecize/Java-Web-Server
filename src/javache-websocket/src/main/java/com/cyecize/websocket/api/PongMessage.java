package com.cyecize.websocket.api;

import java.nio.ByteBuffer;

public final class PongMessage implements WebSocketMessage<ByteBuffer> {

    private final byte[] payload;

    public PongMessage(byte[] payload) {
        this.payload = payload != null ? payload.clone() : new byte[0];
    }

    @Override
    public ByteBuffer getPayload() {
        return ByteBuffer.wrap(this.payload).asReadOnlyBuffer();
    }

    @Override
    public int getPayloadLength() {
        return this.payload.length;
    }
}
