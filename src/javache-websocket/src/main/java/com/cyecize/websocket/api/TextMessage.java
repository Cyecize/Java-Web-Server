package com.cyecize.websocket.api;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class TextMessage implements WebSocketMessage<String> {

    private final String payload;
    private final byte[] bytes;
    private final boolean last;

    public TextMessage(CharSequence payload) {
        this(payload != null ? payload.toString() : "", true);
    }

    public TextMessage(String payload, boolean isLast) {
        this.payload = Objects.requireNonNullElse(payload, "");
        this.bytes = this.payload.getBytes(StandardCharsets.UTF_8);
        this.last = isLast;
    }

    public TextMessage(byte[] utf8Bytes) {
        this.bytes = utf8Bytes != null ? utf8Bytes.clone() : new byte[0];
        this.payload = new String(this.bytes, StandardCharsets.UTF_8);
        this.last = true;
    }

    @Override
    public String getPayload() {
        return this.payload;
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
