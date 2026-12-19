package com.cyecize.websocket.protocol;

import com.cyecize.http.HttpRequest;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/**
 * RFC 6455 §4 opening handshake validation, Origin (CSWSH) protection, and 101 response writer.
 */
public final class WebSocketHandshake {

    public static final String WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private WebSocketHandshake() {
    }

    /**
     * Fast check indicating whether an incoming HTTP request asks to upgrade to WebSocket.
     */
    public static boolean isWebSocketUpgradeRequest(HttpRequest request) {
        if (request == null || !"GET".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        final String upgrade = request.getHeader("Upgrade");
        if (upgrade == null || !upgrade.toLowerCase(Locale.ROOT).contains("websocket")) {
            return false;
        }
        final String connection = request.getHeader("Connection");
        return connection != null && connection.toLowerCase(Locale.ROOT).contains("upgrade");
    }

    /**
     * Computes the RFC 6455 {@code Sec-WebSocket-Accept} digest for the client's 16-byte Base64 key.
     */
    public static String computeAcceptKey(String secWebSocketKey) {
        if (secWebSocketKey == null || secWebSocketKey.isBlank()) {
            throw new IllegalArgumentException("Missing Sec-WebSocket-Key header.");
        }
        final byte[] decodedKey;
        try {
            decodedKey = Base64.getDecoder().decode(secWebSocketKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Base64 Sec-WebSocket-Key.", ex);
        }
        if (decodedKey.length != 16) {
            throw new IllegalArgumentException("Sec-WebSocket-Key must decode to exactly 16 bytes.");
        }

        try {
            final MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            final byte[] digest = sha1.digest((secWebSocketKey.trim() + WEBSOCKET_GUID).getBytes(StandardCharsets.ISO_8859_1));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 algorithm unavailable.", e);
        }
    }

    /**
     * Enforces Origin validation to defend against Cross-Site WebSocket Hijacking (CSWSH).
     * <ul>
     *     <li>Non-browser clients with no {@code Origin} header are allowed.</li>
     *     <li>If {@code allowedOrigins} contains {@code "*"}, all origins are allowed.</li>
     *     <li>If {@code allowedOrigins} is non-empty, the {@code Origin} must match an allowed entry.</li>
     *     <li>If {@code allowedOrigins} is empty (default), enforces strict same-origin matching
     *         against the request's {@code Host} header.</li>
     * </ul>
     */
    public static boolean isOriginAllowed(HttpRequest request, Set<String> allowedOrigins) {
        final String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return true;
        }
        if (allowedOrigins != null && !allowedOrigins.isEmpty()) {
            for (String allowed : allowedOrigins) {
                if ("*".equals(allowed) || allowed.equalsIgnoreCase(origin.trim())) {
                    return true;
                }
            }
            return false;
        }

        // Default same-origin policy: Origin authority (host[:port]) must match Host header
        final String hostHeader = request.getHost();
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        try {
            final URI originUri = URI.create(origin.trim());
            final String originHost = originUri.getHost();
            if (originHost == null) {
                return false;
            }
            final int originPort = originUri.getPort();
            final String originAuthority = originPort >= 0 ? (originHost + ":" + originPort) : originHost;
            final String normalizedHost = hostHeader.trim();
            if (originAuthority.equalsIgnoreCase(normalizedHost)) {
                return true;
            }
            // Also match when Origin omits default port (:80 / :443) or Host includes/omits default port
            final int hostColon = normalizedHost.lastIndexOf(':');
            final String hostOnly = hostColon > 0 ? normalizedHost.substring(0, hostColon) : normalizedHost;
            final String hostPort = hostColon > 0 ? normalizedHost.substring(hostColon + 1) : "";
            final boolean isDefaultPort = ("http".equalsIgnoreCase(originUri.getScheme()) && (originPort == -1 || originPort == 80) && (hostPort.isEmpty() || "80".equals(hostPort)))
                    || ("https".equalsIgnoreCase(originUri.getScheme()) && (originPort == -1 || originPort == 443) && (hostPort.isEmpty() || "443".equals(hostPort)));
            return isDefaultPort && originHost.equalsIgnoreCase(hostOnly);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static void writeSwitchingProtocols(OutputStream outputStream, String acceptKey) throws IOException {
        final String response = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acceptKey + "\r\n"
                + "\r\n";
        outputStream.write(response.getBytes(StandardCharsets.ISO_8859_1));
        outputStream.flush();
    }
}
