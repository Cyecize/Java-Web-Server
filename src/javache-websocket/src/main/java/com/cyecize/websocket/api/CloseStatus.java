package com.cyecize.websocket.api;

import java.util.Objects;

/**
 * RFC 6455 WebSocket close status code and optional reason phrase.
 */
public final class CloseStatus {

    public static final CloseStatus NORMAL = new CloseStatus(1000);
    public static final CloseStatus GOING_AWAY = new CloseStatus(1001);
    public static final CloseStatus PROTOCOL_ERROR = new CloseStatus(1002);
    public static final CloseStatus NOT_ACCEPTABLE = new CloseStatus(1003);
    public static final CloseStatus NO_STATUS_CODE = new CloseStatus(1005);
    public static final CloseStatus NO_CLOSE_FRAME = new CloseStatus(1006);
    public static final CloseStatus BAD_DATA = new CloseStatus(1007);
    public static final CloseStatus POLICY_VIOLATION = new CloseStatus(1008);
    public static final CloseStatus TOO_BIG_TO_PROCESS = new CloseStatus(1009);
    public static final CloseStatus REQUIRED_EXTENSION = new CloseStatus(1010);
    public static final CloseStatus SERVER_ERROR = new CloseStatus(1011);

    private final int code;
    private final String reason;

    public CloseStatus(int code) {
        this(code, null);
    }

    public CloseStatus(int code, String reason) {
        if (code < 1000 || code >= 5000) {
            throw new IllegalArgumentException("Invalid WebSocket close code: " + code);
        }
        this.code = code;
        this.reason = reason;
    }

    public int getCode() {
        return this.code;
    }

    public String getReason() {
        return this.reason;
    }

    public CloseStatus withReason(String reason) {
        return new CloseStatus(this.code, reason);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CloseStatus other)) return false;
        return this.code == other.code && Objects.equals(this.reason, other.reason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.code, this.reason);
    }

    @Override
    public String toString() {
        return "CloseStatus[code=" + this.code + ", reason=" + this.reason + "]";
    }
}
