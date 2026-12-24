package com.cyecize.websocket.protocol;

import com.cyecize.websocket.api.CloseStatus;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Pure Java 25 RFC 6455 binary frame codec (client-to-server masked frame reader +
 * server-to-client unmasked frame writer).
 */
public final class WebSocketFrameCodec {

    public static final int OPCODE_CONTINUATION = 0x0;
    public static final int OPCODE_TEXT = 0x1;
    public static final int OPCODE_BINARY = 0x2;
    public static final int OPCODE_CLOSE = 0x8;
    public static final int OPCODE_PING = 0x9;
    public static final int OPCODE_PONG = 0xA;

    private WebSocketFrameCodec() {
    }

    public record Frame(boolean fin, int opcode, byte[] payload) {
        public boolean isControl() {
            return (this.opcode & 0x08) != 0;
        }
    }

    public static final class WebSocketProtocolException extends IOException {
        private final CloseStatus closeStatus;

        public WebSocketProtocolException(CloseStatus closeStatus, String message) {
            super(message);
            this.closeStatus = closeStatus;
        }

        public CloseStatus getCloseStatus() {
            return this.closeStatus;
        }
    }

    /**
     * Reads a single client-to-server RFC 6455 frame. Returns {@code null} on clean stream EOF
     * between frames. Enforces client masking, RSV=0, control frame rules, and {@code maxFramePayload}.
     */
    public static Frame readClientFrame(InputStream in, int maxFramePayload) throws IOException {
        final int b0 = in.read();
        if (b0 == -1) {
            return null;
        }
        final int b1 = in.read();
        if (b1 == -1) {
            throw new EOFException("Unexpected EOF in WebSocket frame header.");
        }

        final boolean fin = (b0 & 0x80) != 0;
        final int rsv = b0 & 0x70;
        final int opcode = b0 & 0x0F;

        if (rsv != 0) {
            throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Non-zero RSV bits without negotiated extensions.");
        }

        if (!isValidOpcode(opcode)) {
            throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Unknown WebSocket opcode: " + opcode);
        }

        final boolean masked = (b1 & 0x80) != 0;
        if (!masked) {
            throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Client WebSocket frames MUST be masked (RFC 6455 §5.1).");
        }

        long payloadLength = b1 & 0x7F;
        if (payloadLength == 126) {
            final byte[] ext = readExact(in, 2);
            payloadLength = ((ext[0] & 0xFF) << 8) | (ext[1] & 0xFF);
        } else if (payloadLength == 127) {
            final byte[] ext = readExact(in, 8);
            if ((ext[0] & 0x80) != 0) {
                throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "64-bit WebSocket payload length MSB must be 0.");
            }
            payloadLength = 0L;
            for (int i = 0; i < 8; i++) {
                payloadLength = (payloadLength << 8) | (ext[i] & 0xFFL);
            }
        }

        final boolean isControl = (opcode & 0x08) != 0;
        if (isControl) {
            if (!fin) {
                throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Control frames must not be fragmented.");
            }
            if (payloadLength > 125) {
                throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Control frame payload exceeds 125 bytes.");
            }
        }

        if (payloadLength > maxFramePayload) {
            throw new WebSocketProtocolException(CloseStatus.TOO_BIG_TO_PROCESS,
                    "WebSocket frame payload (" + payloadLength + ") exceeds limit (" + maxFramePayload + ").");
        }

        final byte[] maskKey = readExact(in, 4);
        final byte[] payload = readExact(in, (int) payloadLength);
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (payload[i] ^ maskKey[i & 3]);
        }

        return new Frame(fin, opcode, payload);
    }

    /**
     * Writes an unmasked server-to-client RFC 6455 frame and flushes.
     */
    public static void writeServerFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        final byte[] data = payload != null ? payload : new byte[0];
        final int len = data.length;

        out.write(0x80 | (opcode & 0x0F));
        if (len <= 125) {
            out.write(len);
        } else if (len <= 65535) {
            out.write(126);
            out.write((len >>> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(127);
            final long longLen = len;
            for (int shift = 56; shift >= 0; shift -= 8) {
                out.write((int) ((longLen >>> shift) & 0xFF));
            }
        }

        if (len > 0) {
            out.write(data);
        }
        out.flush();
    }

    public static byte[] encodeClosePayload(CloseStatus status) {
        if (status == null) {
            return new byte[0];
        }
        final byte[] reasonBytes = status.getReason() != null
                ? status.getReason().getBytes(StandardCharsets.UTF_8)
                : new byte[0];
        final int maxReason = Math.min(reasonBytes.length, 123);
        final byte[] payload = new byte[2 + maxReason];
        payload[0] = (byte) ((status.getCode() >>> 8) & 0xFF);
        payload[1] = (byte) (status.getCode() & 0xFF);
        if (maxReason > 0) {
            System.arraycopy(reasonBytes, 0, payload, 2, maxReason);
        }
        return payload;
    }

    public static CloseStatus decodeClosePayload(byte[] payload) throws WebSocketProtocolException {
        if (payload == null || payload.length == 0) {
            return CloseStatus.NO_STATUS_CODE;
        }
        if (payload.length == 1) {
            throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Invalid 1-byte close payload.");
        }
        final int code = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
        if (!isValidWireCloseCode(code)) {
            throw new WebSocketProtocolException(CloseStatus.PROTOCOL_ERROR, "Invalid close status code: " + code);
        }
        String reason = null;
        if (payload.length > 2) {
            reason = decodeStrictUtf8(payload, 2, payload.length - 2);
        }
        return new CloseStatus(code, reason);
    }

    public static String decodeStrictUtf8(byte[] bytes, int off, int len) throws WebSocketProtocolException {
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes, off, len)).toString();
        } catch (CharacterCodingException ex) {
            throw new WebSocketProtocolException(CloseStatus.BAD_DATA, "Invalid UTF-8 payload in WebSocket text/close frame.");
        }
    }

    private static boolean isValidOpcode(int opcode) {
        return opcode == OPCODE_CONTINUATION
                || opcode == OPCODE_TEXT
                || opcode == OPCODE_BINARY
                || opcode == OPCODE_CLOSE
                || opcode == OPCODE_PING
                || opcode == OPCODE_PONG;
    }

    private static boolean isValidWireCloseCode(int code) {
        if (code >= 3000 && code <= 4999) {
            return true;
        }
        return code == 1000 || code == 1001 || code == 1002 || code == 1003
                || code == 1007 || code == 1008 || code == 1009 || code == 1010 || code == 1011;
    }

    private static byte[] readExact(InputStream in, int length) throws IOException {
        if (length == 0) {
            return new byte[0];
        }
        if (length <= 8192) {
            final byte[] buf = new byte[length];
            int offset = 0;
            while (offset < length) {
                final int read = in.read(buf, offset, length - offset);
                if (read == -1) {
                    throw new EOFException("Unexpected EOF while reading WebSocket frame.");
                }
                offset += read;
            }
            return buf;
        }

        // Stream larger payloads incrementally to avoid pre-allocating up to maxFramePayload before bytes arrive
        final ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        final byte[] chunk = new byte[8192];
        int remaining = length;
        while (remaining > 0) {
            final int read = in.read(chunk, 0, Math.min(remaining, chunk.length));
            if (read == -1) {
                throw new EOFException("Unexpected EOF while reading WebSocket frame.");
            }
            out.write(chunk, 0, read);
            remaining -= read;
        }
        return out.toByteArray();
    }
}
