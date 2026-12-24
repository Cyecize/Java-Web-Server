package com.cyecize.websocket.handler;

import com.cyecize.http.Http1ResponseWriter;
import com.cyecize.http.HttpCookie;
import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpSessionStorage;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.PreDestroy;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.ResourceAccessGuardRegistry;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletRequestImpl;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.HttpSoletResponseImpl;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.websocket.api.BinaryMessage;
import com.cyecize.websocket.api.CloseStatus;
import com.cyecize.websocket.api.HandshakeInterceptor;
import com.cyecize.websocket.api.PongMessage;
import com.cyecize.websocket.api.TextMessage;
import com.cyecize.websocket.api.WebSocketHandler;
import com.cyecize.websocket.protocol.WebSocketFrameCodec;
import com.cyecize.websocket.protocol.WebSocketHandshake;
import com.cyecize.websocket.protocol.WebSocketSessionImpl;
import com.cyecize.websocket.registry.WebSocketEndpointRegistry;
import com.cyecize.websocket.registry.WebSocketEndpointRegistry.WebSocketEndpoint;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Javache {@link RequestHandler} implementing native RFC 6455 WebSockets directly on the main HTTP port.
 * <p>
 * Runs at {@code order() = 0} (after {@code ToyoteRequestHandler} and before static/Solet handlers).
 * Non-WebSocket HTTP requests pass through in O(1) time. Upgraded connections run their frame loop
 * synchronously on the connection's Java 25 Virtual Thread.
 */
@Service
public class WebSocketRequestHandler implements RequestHandler {

    private static final String SESSION_COOKIE_NAME = "JAVACHE_SESSION_ID";

    private final LoggingService loggingService;

    @Autowired
    public WebSocketRequestHandler(LoggingService loggingService) {
        this.loggingService = loggingService;
    }

    @Override
    public void init() {
    }

    @PreDestroy
    public void destroy() {
        WebSocketEndpointRegistry.closeAllActiveSessions();
    }

    @Override
    public int order() {
        return 0;
    }

    @Override
    public boolean handleRequest(InputStream inputStream, OutputStream outputStream, RequestHandlerSharedData sharedData)
            throws IOException {
        final HttpRequest request = sharedData.getObject(SharedDataPropertyNames.HTTP_REQUEST, HttpRequest.class);
        if (!WebSocketHandshake.isWebSocketUpgradeRequest(request)) {
            return false;
        }

        final WebSocketEndpoint endpoint = WebSocketEndpointRegistry.match(request.getRequestURL());
        if (endpoint == null) {
            return false;
        }

        final HttpResponse response = sharedData.getObject(SharedDataPropertyNames.HTTP_RESPONSE, HttpResponse.class);
        sharedData.putObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE, Boolean.FALSE);

        // 1. Validate RFC 6455 WebSocket version and Sec-WebSocket-Key
        final String version = request.getHeader("Sec-WebSocket-Version");
        if (!"13".equals(version != null ? version.trim() : null)) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            response.addHeader("Sec-WebSocket-Version", "13");
            response.addHeader("Connection", "close");
            response.setContent("Unsupported Sec-WebSocket-Version; version 13 required.");
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return true;
        }

        final String acceptKey;
        try {
            acceptKey = WebSocketHandshake.computeAcceptKey(request.getHeader("Sec-WebSocket-Key"));
        } catch (IllegalArgumentException ex) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            response.addHeader("Connection", "close");
            response.setContent(ex.getMessage());
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return true;
        }

        // 2. Origin (CSWSH) validation
        if (!WebSocketHandshake.isOriginAllowed(request, endpoint.getAllowedOrigins())) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            response.addHeader("Connection", "close");
            response.setContent("WebSocket origin not allowed.");
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return true;
        }

        // 2b. Enforce server-level ResourceAccessGuards (e.g. Summer SecurityFilterChain / SecurityConfig)
        if (!ResourceAccessGuardRegistry.checkAccess(request, response, outputStream, sharedData)) {
            return true;
        }

        // 3. Prepare HttpSoletRequest (with existing HttpSession if present) & run HandshakeInterceptors
        final HttpSoletRequest soletRequest = new HttpSoletRequestImpl(request);
        soletRequest.setContextPath(endpoint.getContextPath());
        final HttpSession existingSession = resolveExistingSession(request, endpoint.getSoletConfig(), endpoint.getContextPath());
        if (existingSession != null) {
            soletRequest.setSession(existingSession);
        }
        final HttpSoletResponse soletResponse = new HttpSoletResponseImpl(response, outputStream, request);

        final Map<String, Object> attributes = new HashMap<>();
        final List<HandshakeInterceptor> executedInterceptors = new ArrayList<>();
        Exception handshakeException = null;
        try {
            for (HandshakeInterceptor interceptor : endpoint.getInterceptors()) {
                final boolean proceed = interceptor.beforeHandshake(soletRequest, soletResponse, endpoint.getHandler(), attributes);
                executedInterceptors.add(interceptor);
                if (!proceed) {
                    if (!soletResponse.getOutputStream().isDirty()) {
                        if (soletResponse.getStatusCode() == null) {
                            soletResponse.setStatusCode(HttpStatus.FORBIDDEN);
                        }
                        soletResponse.addHeader("Connection", "close");
                        soletResponse.getOutputStream().write();
                    }
                    invokeAfterHandshake(executedInterceptors, soletRequest, soletResponse, endpoint.getHandler(), null);
                    return true;
                }
            }
        } catch (Exception ex) {
            handshakeException = ex;
            invokeAfterHandshake(executedInterceptors, soletRequest, soletResponse, endpoint.getHandler(), ex);
            if (!soletResponse.getOutputStream().isDirty()) {
                soletResponse.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
                soletResponse.addHeader("Connection", "close");
                soletResponse.setContent("WebSocket handshake error.");
                soletResponse.getOutputStream().write();
            }
            if (this.loggingService != null) {
                this.loggingService.printStackTrace(ex);
            }
            return true;
        }

        // 4. Complete HTTP 101 Switching Protocols handshake
        sharedData.putObject(SharedDataPropertyNames.CONNECTION_UPGRADED, Boolean.TRUE);
        final Socket socket = sharedData.getObject(SharedDataPropertyNames.CLIENT_CONNECTION, Socket.class);
        if (socket != null && !socket.isClosed() && socket.isConnected()) {
            try {
                // Disable short HTTP read timeout so idle WebSocket connections remain open indefinitely
                socket.setSoTimeout(0);
            } catch (SocketException ignored) {
            }
        }

        WebSocketHandshake.writeSwitchingProtocols(outputStream, acceptKey);
        invokeAfterHandshake(executedInterceptors, soletRequest, soletResponse, endpoint.getHandler(), handshakeException);

        // 5. Run WebSocket session lifecycle & RFC 6455 frame read loop on this Virtual Thread
        final WebSocketSessionImpl session = new WebSocketSessionImpl(
                request.getRawRequestTarget(),
                request.getRequestURL(),
                request.getHeaders(),
                request.getQueryParameters(),
                attributes,
                socket,
                outputStream
        );
        WebSocketEndpointRegistry.addActiveSession(session);
        this.runSessionLoop(session, endpoint, inputStream);
        return true;
    }

    private void runSessionLoop(WebSocketSessionImpl session, WebSocketEndpoint endpoint, InputStream inputStream) {
        final WebSocketHandler handler = endpoint.getHandler();
        final int maxMessageSize = endpoint.getMaxMessageSize();
        CloseStatus closeStatus = CloseStatus.NORMAL;

        try {
            handler.afterConnectionEstablished(session);

            int fragmentedOpcode = -1;
            ByteArrayOutputStream fragmentBuffer = null;

            while (session.isOpen()) {
                final WebSocketFrameCodec.Frame frame;
                try {
                    frame = WebSocketFrameCodec.readClientFrame(inputStream, maxMessageSize);
                } catch (WebSocketFrameCodec.WebSocketProtocolException protoEx) {
                    closeStatus = protoEx.getCloseStatus();
                    safeClose(session, closeStatus);
                    safeTransportError(handler, session, protoEx);
                    break;
                } catch (EOFException | SocketException eof) {
                    closeStatus = session.isOpen() ? CloseStatus.NO_CLOSE_FRAME : CloseStatus.NORMAL;
                    break;
                }

                if (frame == null) {
                    closeStatus = session.isOpen() ? CloseStatus.NO_CLOSE_FRAME : CloseStatus.NORMAL;
                    break;
                }

                final int opcode = frame.opcode();

                // Control frames (may arrive interleaved between fragments!)
                if (opcode == WebSocketFrameCodec.OPCODE_PING) {
                    session.sendPong(frame.payload());
                    continue;
                }
                if (opcode == WebSocketFrameCodec.OPCODE_PONG) {
                    handler.handleMessage(session, new PongMessage(frame.payload()));
                    continue;
                }
                if (opcode == WebSocketFrameCodec.OPCODE_CLOSE) {
                    try {
                        closeStatus = WebSocketFrameCodec.decodeClosePayload(frame.payload());
                    } catch (WebSocketFrameCodec.WebSocketProtocolException protoEx) {
                        closeStatus = protoEx.getCloseStatus();
                    }
                    safeClose(session, closeStatus);
                    break;
                }

                // Data frames (text / binary / continuation)
                if (opcode == WebSocketFrameCodec.OPCODE_TEXT || opcode == WebSocketFrameCodec.OPCODE_BINARY) {
                    if (fragmentedOpcode != -1) {
                        closeStatus = CloseStatus.PROTOCOL_ERROR;
                        safeClose(session, closeStatus);
                        break;
                    }
                    if (frame.fin()) {
                        this.dispatchDataMessage(session, handler, opcode, frame.payload());
                    } else {
                        fragmentedOpcode = opcode;
                        fragmentBuffer = new ByteArrayOutputStream(frame.payload().length);
                        fragmentBuffer.write(frame.payload());
                    }
                } else if (opcode == WebSocketFrameCodec.OPCODE_CONTINUATION) {
                    if (fragmentedOpcode == -1 || fragmentBuffer == null) {
                        closeStatus = CloseStatus.PROTOCOL_ERROR;
                        safeClose(session, closeStatus);
                        break;
                    }
                    if (fragmentBuffer.size() + frame.payload().length > maxMessageSize) {
                        closeStatus = CloseStatus.TOO_BIG_TO_PROCESS;
                        safeClose(session, closeStatus);
                        break;
                    }
                    fragmentBuffer.write(frame.payload());
                    if (frame.fin()) {
                        final byte[] assembled = fragmentBuffer.toByteArray();
                        final int assembledOpcode = fragmentedOpcode;
                        fragmentedOpcode = -1;
                        fragmentBuffer = null;
                        this.dispatchDataMessage(session, handler, assembledOpcode, assembled);
                    }
                }
            }
        } catch (WebSocketFrameCodec.WebSocketProtocolException protoEx) {
            closeStatus = protoEx.getCloseStatus();
            safeClose(session, closeStatus);
            safeTransportError(handler, session, protoEx);
        } catch (Throwable ex) {
            closeStatus = CloseStatus.SERVER_ERROR;
            safeTransportError(handler, session, ex);
            safeClose(session, closeStatus);
        } finally {
            session.markClosed();
            WebSocketEndpointRegistry.removeActiveSession(session);
            try {
                handler.afterConnectionClosed(session, closeStatus);
            } catch (Throwable t) {
                if (this.loggingService != null) {
                    this.loggingService.printStackTrace(t);
                }
            }
        }
    }

    private void dispatchDataMessage(WebSocketSessionImpl session,
                                     WebSocketHandler handler,
                                     int opcode,
                                     byte[] payload) throws Exception {
        if (opcode == WebSocketFrameCodec.OPCODE_TEXT) {
            final String text = WebSocketFrameCodec.decodeStrictUtf8(payload, 0, payload.length);
            handler.handleMessage(session, new TextMessage(text));
        } else {
            handler.handleMessage(session, new BinaryMessage(payload));
        }
    }

    private void safeTransportError(WebSocketHandler handler, WebSocketSessionImpl session, Throwable error) {
        try {
            handler.handleTransportError(session, error);
        } catch (Throwable t) {
            if (this.loggingService != null) {
                this.loggingService.printStackTrace(t);
            }
        }
    }

    private static void safeClose(WebSocketSessionImpl session, CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException ignored) {
        }
    }

    private static void invokeAfterHandshake(List<HandshakeInterceptor> interceptors,
                                             HttpSoletRequest request,
                                             HttpSoletResponse response,
                                             WebSocketHandler handler,
                                             Exception ex) {
        for (int i = interceptors.size() - 1; i >= 0; i--) {
            try {
                interceptors.get(i).afterHandshake(request, response, handler, ex);
            } catch (Throwable ignored) {
            }
        }
    }

    private static HttpSession resolveExistingSession(HttpRequest request, SoletConfig soletConfig, String contextPath) {
        if (request.getSession() != null && request.getSession().isValid()) {
            return request.getSession();
        }
        if (soletConfig == null) {
            return null;
        }
        final Object storageObj = soletConfig.getAttribute(SoletConstants.SOLET_CONFIG_SESSION_STORAGE_KEY);
        if (!(storageObj instanceof HttpSessionStorage sessionStorage)) {
            return null;
        }
        HttpCookie cookie = null;
        if (contextPath != null && !contextPath.isEmpty() && !"/".equals(contextPath)) {
            final String sanitized = contextPath.replaceAll("[^a-zA-Z0-9_-]", "_");
            cookie = request.getCookie(SESSION_COOKIE_NAME + "_" + sanitized);
        }
        if (cookie == null) {
            cookie = request.getCookie(SESSION_COOKIE_NAME);
        }
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return null;
        }
        final HttpSession session = sessionStorage.getSession(cookie.getValue());
        return (session != null && session.isValid()) ? session : null;
    }
}
