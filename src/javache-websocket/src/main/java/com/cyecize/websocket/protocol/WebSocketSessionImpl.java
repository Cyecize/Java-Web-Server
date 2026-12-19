package com.cyecize.websocket.protocol;

import com.cyecize.websocket.api.BinaryMessage;
import com.cyecize.websocket.api.CloseStatus;
import com.cyecize.websocket.api.PongMessage;
import com.cyecize.websocket.api.TextMessage;
import com.cyecize.websocket.api.WebSocketMessage;
import com.cyecize.websocket.api.WebSocketSession;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe RFC 6455 {@link WebSocketSession} implementation with synchronized per-session
 * frame writing so multiple server threads can broadcast safely to the same client.
 */
public class WebSocketSessionImpl implements WebSocketSession {

    private final String id = UUID.randomUUID().toString();

    private final String uri;

    private final String path;

    private final Map<String, String> headers;

    private final Map<String, String> queryParameters;

    private final ConcurrentHashMap<String, Object> attributes;

    private final InetSocketAddress remoteAddress;

    private final Socket socket;

    private final OutputStream outputStream;

    private final Object writeLock = new Object();

    private final AtomicBoolean open = new AtomicBoolean(true);

    private final AtomicBoolean closeFrameSent = new AtomicBoolean(false);

    public WebSocketSessionImpl(String uri,
                                String path,
                                Map<String, String> headers,
                                Map<String, String> queryParameters,
                                Map<String, Object> initialAttributes,
                                Socket socket,
                                OutputStream outputStream) {
        this.uri = uri;
        this.path = path;
        final Map<String, String> hdrCopy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            hdrCopy.putAll(headers);
        }
        this.headers = Collections.unmodifiableMap(hdrCopy);
        this.queryParameters = queryParameters != null
                ? Collections.unmodifiableMap(new ConcurrentHashMap<>(queryParameters))
                : Collections.emptyMap();
        this.attributes = new ConcurrentHashMap<>();
        if (initialAttributes != null) {
            this.attributes.putAll(initialAttributes);
        }
        this.socket = socket;
        this.outputStream = outputStream;
        this.remoteAddress = (socket != null && socket.getRemoteSocketAddress() instanceof InetSocketAddress isa)
                ? isa
                : null;
    }

    @Override
    public String getId() {
        return this.id;
    }

    @Override
    public String getUri() {
        return this.uri;
    }

    @Override
    public String getPath() {
        return this.path;
    }

    @Override
    public Map<String, String> getHeaders() {
        return this.headers;
    }

    @Override
    public Map<String, String> getQueryParameters() {
        return this.queryParameters;
    }

    @Override
    public Map<String, Object> getAttributes() {
        return this.attributes;
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
        return this.remoteAddress;
    }

    @Override
    public boolean isOpen() {
        return this.open.get() && (this.socket == null || !this.socket.isClosed());
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) throws IOException {
        if (!this.isOpen()) {
            throw new IOException("WebSocket session is closed.");
        }
        synchronized (this.writeLock) {
            if (!this.isOpen()) {
                throw new IOException("WebSocket session is closed.");
            }
            if (message instanceof TextMessage textMessage) {
                WebSocketFrameCodec.writeServerFrame(this.outputStream, WebSocketFrameCodec.OPCODE_TEXT, textMessage.asBytes());
            } else if (message instanceof BinaryMessage binaryMessage) {
                WebSocketFrameCodec.writeServerFrame(this.outputStream, WebSocketFrameCodec.OPCODE_BINARY, binaryMessage.asBytes());
            } else if (message instanceof PongMessage pongMessage) {
                final byte[] bytes = new byte[pongMessage.getPayloadLength()];
                pongMessage.getPayload().get(bytes);
                WebSocketFrameCodec.writeServerFrame(this.outputStream, WebSocketFrameCodec.OPCODE_PONG, bytes);
            } else {
                throw new IllegalArgumentException("Unsupported WebSocketMessage type: " + message);
            }
        }
    }

    @Override
    public void sendPing(byte[] payload) throws IOException {
        if (!this.isOpen()) {
            throw new IOException("WebSocket session is closed.");
        }
        if (payload != null && payload.length > 125) {
            throw new IllegalArgumentException("Ping payload must not exceed 125 bytes.");
        }
        synchronized (this.writeLock) {
            if (!this.isOpen()) {
                throw new IOException("WebSocket session is closed.");
            }
            WebSocketFrameCodec.writeServerFrame(this.outputStream, WebSocketFrameCodec.OPCODE_PING, payload);
        }
    }

    public void sendPong(byte[] payload) throws IOException {
        if (!this.isOpen()) {
            return;
        }
        synchronized (this.writeLock) {
            if (!this.isOpen()) {
                return;
            }
            WebSocketFrameCodec.writeServerFrame(this.outputStream, WebSocketFrameCodec.OPCODE_PONG, payload);
        }
    }

    @Override
    public void close() throws IOException {
        this.close(CloseStatus.NORMAL);
    }

    @Override
    public void close(CloseStatus status) throws IOException {
        this.open.set(false);
        synchronized (this.writeLock) {
            if (this.closeFrameSent.compareAndSet(false, true)) {
                try {
                    if (this.socket == null || !this.socket.isClosed()) {
                        WebSocketFrameCodec.writeServerFrame(
                                this.outputStream,
                                WebSocketFrameCodec.OPCODE_CLOSE,
                                WebSocketFrameCodec.encodeClosePayload(status)
                        );
                    }
                } catch (IOException ignored) {
                }
            }
            if (this.socket != null && !this.socket.isClosed()) {
                try {
                    this.socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public void markClosed() {
        this.open.set(false);
    }
}
