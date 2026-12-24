package com.cyecize.websocket;

import com.cyecize.http.HttpRequestImpl;
import com.cyecize.websocket.api.CloseStatus;
import com.cyecize.websocket.protocol.WebSocketFrameCodec;
import com.cyecize.websocket.protocol.WebSocketHandshake;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WebSocketProtocolUnitTest {

    @Test
    void rfc6455OfficialHandshakeTestVectorMatches() {
        // RFC 6455 §1.3 / §4.2.2 canonical test vector
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
                WebSocketHandshake.computeAcceptKey("dGhlIHNhbXBsZSBub25jZQ=="));
        assertThrows(IllegalArgumentException.class, () -> WebSocketHandshake.computeAcceptKey("too-short"));
        assertThrows(IllegalArgumentException.class, () -> WebSocketHandshake.computeAcceptKey(null));
    }

    @Test
    void originValidationPreventsCrossSiteWebSocketHijackingByDefault() {
        HttpRequestImpl sameOrigin = new HttpRequestImpl();
        sameOrigin.addHeader("Host", "app.cyecize.fun");
        sameOrigin.addHeader("Origin", "https://app.cyecize.fun");
        assertTrue(WebSocketHandshake.isOriginAllowed(sameOrigin, Set.of()));

        HttpRequestImpl crossOrigin = new HttpRequestImpl();
        crossOrigin.addHeader("Host", "app.cyecize.fun");
        crossOrigin.addHeader("Origin", "https://evil.example");
        assertFalse(WebSocketHandshake.isOriginAllowed(crossOrigin, Set.of()), "Cross-origin must be blocked by default");
        assertTrue(WebSocketHandshake.isOriginAllowed(crossOrigin, Set.of("*")));
        assertTrue(WebSocketHandshake.isOriginAllowed(crossOrigin, Set.of("https://evil.example")));

        HttpRequestImpl nonBrowser = new HttpRequestImpl();
        nonBrowser.addHeader("Host", "app.cyecize.fun");
        assertTrue(WebSocketHandshake.isOriginAllowed(nonBrowser, Set.of()));
    }

    @Test
    void frameCodecUnmasksClientFramesAndEnforcesRfc6455SecurityRules() throws IOException {
        // Valid masked text frame "Hello"
        byte[] mask = {0x37, (byte) 0xfa, 0x21, 0x3d};
        byte[] plain = "Hello".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        raw.write(0x81); // FIN=1, TEXT
        raw.write(0x80 | plain.length); // MASK=1
        raw.write(mask);
        for (int i = 0; i < plain.length; i++) {
            raw.write(plain[i] ^ mask[i & 3]);
        }

        WebSocketFrameCodec.Frame frame = WebSocketFrameCodec.readClientFrame(
                new ByteArrayInputStream(raw.toByteArray()), 1024);
        assertNotNull(frame);
        assertTrue(frame.fin());
        assertEquals(WebSocketFrameCodec.OPCODE_TEXT, frame.opcode());
        assertEquals("Hello", new String(frame.payload(), StandardCharsets.UTF_8));

        // Unmasked client frame MUST fail with 1002 PROTOCOL_ERROR
        byte[] unmasked = {(byte) 0x81, 0x05, 'H', 'e', 'l', 'l', 'o'};
        var unmaskedEx = assertThrows(WebSocketFrameCodec.WebSocketProtocolException.class,
                () -> WebSocketFrameCodec.readClientFrame(new ByteArrayInputStream(unmasked), 1024));
        assertEquals(CloseStatus.PROTOCOL_ERROR, unmaskedEx.getCloseStatus());

        // Oversized payload MUST fail with 1009 TOO_BIG_TO_PROCESS
        byte[] oversized = {(byte) 0x81, (byte) (0x80 | 20), 1, 2, 3, 4};
        var bigEx = assertThrows(WebSocketFrameCodec.WebSocketProtocolException.class,
                () -> WebSocketFrameCodec.readClientFrame(new ByteArrayInputStream(oversized), 10));
        assertEquals(CloseStatus.TOO_BIG_TO_PROCESS, bigEx.getCloseStatus());

        // Non-zero RSV MUST fail with 1002 PROTOCOL_ERROR
        byte[] badRsv = {(byte) 0xC1, (byte) 0x80, 1, 2, 3, 4};
        var rsvEx = assertThrows(WebSocketFrameCodec.WebSocketProtocolException.class,
                () -> WebSocketFrameCodec.readClientFrame(new ByteArrayInputStream(badRsv), 1024));
        assertEquals(CloseStatus.PROTOCOL_ERROR, rsvEx.getCloseStatus());

        // Invalid UTF-8 MUST fail with 1007 BAD_DATA
        byte[] invalidUtf8 = {(byte) 0xFF, (byte) 0xFE};
        var utfEx = assertThrows(WebSocketFrameCodec.WebSocketProtocolException.class,
                () -> WebSocketFrameCodec.decodeStrictUtf8(invalidUtf8, 0, invalidUtf8.length));
        assertEquals(CloseStatus.BAD_DATA, utfEx.getCloseStatus());

        // Close payload round-trip
        byte[] encoded = WebSocketFrameCodec.encodeClosePayload(CloseStatus.NORMAL.withReason("bye"));
        CloseStatus decoded = WebSocketFrameCodec.decodeClosePayload(encoded);
        assertEquals(1000, decoded.getCode());
        assertEquals("bye", decoded.getReason());

        // Truncated large frame (>8KB) must throw EOFException without pre-allocating declared payload size
        byte[] truncatedLarge = {(byte) 0x82, (byte) 0xFE, 0x50, 0x00, 1, 2, 3, 4}; // 20480 bytes declared, 0 bytes sent
        assertThrows(java.io.EOFException.class,
                () -> WebSocketFrameCodec.readClientFrame(new ByteArrayInputStream(truncatedLarge), 1024 * 1024));

        // Valid 20KB masked binary frame reads incrementally and unmasks cleanly
        int bigLen = 20_000;
        byte[] bigMask = {0x12, 0x34, 0x56, 0x78};
        byte[] bigFrame = new byte[2 + 2 + 4 + bigLen];
        bigFrame[0] = (byte) 0x82; // FIN + BINARY
        bigFrame[1] = (byte) (0x80 | 126);
        bigFrame[2] = (byte) ((bigLen >>> 8) & 0xFF);
        bigFrame[3] = (byte) (bigLen & 0xFF);
        System.arraycopy(bigMask, 0, bigFrame, 4, 4);
        for (int i = 0; i < bigLen; i++) {
            bigFrame[8 + i] = (byte) ((i & 0xFF) ^ bigMask[i & 3]);
        }
        var parsedBig = WebSocketFrameCodec.readClientFrame(new ByteArrayInputStream(bigFrame), 1024 * 1024);
        assertEquals(bigLen, parsedBig.payload().length);
        assertEquals((byte) 0x00, parsedBig.payload()[0]);
        assertEquals((byte) (19_999 & 0xFF), parsedBig.payload()[bigLen - 1]);
    }
}
