package com.cyecize.websocket.api;

import java.nio.ByteBuffer;

public final class BinaryMessage implements WebSocketMessage<ByteBuffer> {

    private final byte[] bytes;
    private final boolean last;

    public BinaryMessage(byte[] payload) {
        this(payload, true);
    }

    public BinaryMessage(byte[] payload, boolean isLast) {
        this.bytes = payload != null ? payload.clone() : new byte[0];
        this.last = isLast;
    }

    public BinaryMessage(ByteBuffer buffer) {
        if (buffer == null) {
            this.bytes = new byte[0];
        } else {
            final ByteBuffer dup = buffer.duplicate();
            this.bytes = new byte[dup.remaining()];
            dup.get(this.bytes);
        }
        this.last = true;
    }

    @Override
    public ByteBuffer getPayload() {
        return ByteBuffer.wrap(this.bytes).asReadOnlyBuffer();
    }

    public byte[] asBytes() {
        return this.bytes.clone();
    }

    @Override
    public int getPayloadLength() {
        return this.bytes.length;
    }

    @Override
    public boolean isLast() {
        return this.last;
    }
}
