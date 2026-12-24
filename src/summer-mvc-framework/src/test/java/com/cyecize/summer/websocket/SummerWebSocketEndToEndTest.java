package com.cyecize.summer.websocket;

import com.cyecize.http.HttpStatus;
import com.cyecize.javache.embedded.EmbeddedServer;
import com.cyecize.javache.embedded.JavacheEmbedded;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.BeanConfig;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.EnableWebSocket;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.RequestParam;
import com.cyecize.websocket.api.BinaryMessage;
import com.cyecize.websocket.api.BinaryWebSocketHandler;
import com.cyecize.websocket.api.CloseStatus;
import com.cyecize.websocket.api.HandshakeInterceptor;
import com.cyecize.websocket.api.TextMessage;
import com.cyecize.websocket.api.TextWebSocketHandler;
import com.cyecize.websocket.api.WebSocketConfigurer;
import com.cyecize.websocket.api.WebSocketHandler;
import com.cyecize.websocket.api.WebSocketHandlerRegistry;
import com.cyecize.websocket.api.WebSocketSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live end-to-end RFC 6455 WebSocket integration test using JDK 25's built-in
 * {@link java.net.http.WebSocket} client on the SAME HTTP port as Summer MVC:
 * - HandshakeInterceptor with real HttpSession & Summer Principal authentication
 * - Unauthenticated rejection (401) & cross-origin CSWSH rejection (403)
 * - Two-player authenticated real-time broadcast + fragmented text messages + binary echo + ping/pong + clean close
 */
class SummerWebSocketEndToEndTest {

    @WebSolet("/*")
    @EnableWebSocket
    public static class WsTestSolet extends DispatcherSolet {
    }

    public record WsUser(String username) implements UserDetails {
        @Override public String getUsername() { return this.username; }
        @Override public String getPassword() { return ""; }
        @Override public Collection<GrantedAuthority> getAuthorities() { return List.of(); }
    }

    @RestController
    public static class WsAuthController {
        private final Principal principal;

        @Autowired
        public WsAuthController(Principal principal) {
            this.principal = principal;
        }

        @GetMapping("/ws-auth/login")
        public String login(@RequestParam("name") String name) {
            this.principal.setUser(new WsUser(name));
            return "ok:" + name;
        }
    }

    @Component
    public static class AuthHandshakeInterceptor implements HandshakeInterceptor {
        private final Principal principal;

        @Autowired
        public AuthHandshakeInterceptor(Principal principal) {
            this.principal = principal;
        }

        @Override
        public boolean beforeHandshake(HttpSoletRequest request, HttpSoletResponse response,
                                       WebSocketHandler wsHandler, Map<String, Object> attributes) {
            if (!this.principal.isUserPresent()) {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                response.setContent("Login required");
                return false;
            }
            attributes.put("username", this.principal.getUser().getUsername());
            return true;
        }
    }

    @Component
    public static class ChatRoomSocketHandler extends TextWebSocketHandler {
        private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

        @Override
        public void afterConnectionEstablished(WebSocketSession session) throws Exception {
            this.sessions.put(session.getId(), session);
            final String user = (String) session.getAttributes().get("username");
            session.sendText("WELCOME:" + user);
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
            final String user = (String) session.getAttributes().get("username");
            final String broadcast = user + ":" + message.getPayload();
            for (WebSocketSession peer : this.sessions.values()) {
                if (peer.isOpen()) {
                    peer.sendText(broadcast);
                }
            }
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) {
            this.sessions.remove(session.getId());
        }
    }

    @Component
    public static class EchoBinarySocketHandler extends BinaryWebSocketHandler {
        @Override
        protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) throws Exception {
            session.sendMessage(new BinaryMessage(message.asBytes()));
        }
    }

    @BeanConfig
    public static class TestWebSocketConfig implements WebSocketConfigurer {
        private final ChatRoomSocketHandler chatHandler;
        private final AuthHandshakeInterceptor authInterceptor;
        private final EchoBinarySocketHandler binaryHandler;

        @Autowired
        public TestWebSocketConfig(ChatRoomSocketHandler chatHandler,
                                   AuthHandshakeInterceptor authInterceptor,
                                   EchoBinarySocketHandler binaryHandler) {
            this.chatHandler = chatHandler;
            this.authInterceptor = authInterceptor;
            this.binaryHandler = binaryHandler;
        }

        @Override
        public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
            registry.addHandler(this.chatHandler, "/ws/chat")
                    .addInterceptors(this.authInterceptor);
            registry.addHandler(this.binaryHandler, "/ws/bin")
                    .setAllowedOrigins("*");
        }
    }

    @Test
    @Timeout(20)
    void nativeWebSocketsWorkOverMainHttpPortWithSessionAuthFragmentationBinaryAndBroadcast() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", "com.cyecize.summer.websocket");

        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, SummerWebSocketEndToEndTest.class);
             HttpClient anonClient = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .connectTimeout(Duration.ofSeconds(5))
                     .build();
             HttpClient aliceHttp = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                     .build();
             HttpClient bobHttp = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                     .build()) {

            int port = server.getPort();
            String httpBase = "http://127.0.0.1:" + port;
            String wsBase = "ws://127.0.0.1:" + port;

            // 1. Unauthenticated handshake must fail with 401
            ExecutionException unauthEx = assertThrows(ExecutionException.class, () ->
                    anonClient.newWebSocketBuilder()
                            .buildAsync(URI.create(wsBase + "/ws/chat"), new WebSocket.Listener() {})
                            .get(5, TimeUnit.SECONDS));
            assertInstanceOf(java.net.http.WebSocketHandshakeException.class, unauthEx.getCause());
            assertEquals(401, ((java.net.http.WebSocketHandshakeException) unauthEx.getCause()).getResponse().statusCode());

            // 2. Authenticate Alice and Bob via normal Summer HTTP session
            assertEquals("ok:alice", aliceHttp.send(
                    HttpRequest.newBuilder(URI.create(httpBase + "/ws-auth/login?name=alice")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertEquals("ok:bob", bobHttp.send(
                    HttpRequest.newBuilder(URI.create(httpBase + "/ws-auth/login?name=bob")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());

            // 3. Cross-origin CSWSH attempt on /ws/chat (same-origin default) must be rejected with 403
            ExecutionException cswshEx = assertThrows(ExecutionException.class, () ->
                    aliceHttp.newWebSocketBuilder()
                            .header("Origin", "https://evil.attacker")
                            .buildAsync(URI.create(wsBase + "/ws/chat"), new WebSocket.Listener() {})
                            .get(5, TimeUnit.SECONDS));
            assertInstanceOf(java.net.http.WebSocketHandshakeException.class, cswshEx.getCause());
            assertEquals(403, ((java.net.http.WebSocketHandshakeException) cswshEx.getCause()).getResponse().statusCode());

            // 4. Both Alice and Bob connect to ws://127.0.0.1:<port>/ws/chat using their real HTTP session cookie!
            BlockingQueue<String> aliceMsgs = new LinkedBlockingQueue<>();
            BlockingQueue<String> bobMsgs = new LinkedBlockingQueue<>();
            CompletableFuture<ByteBuffer> alicePong = new CompletableFuture<>();

            WebSocket aliceWs = aliceHttp.newWebSocketBuilder()
                    .buildAsync(URI.create(wsBase + "/ws/chat"), textQueueListener(aliceMsgs, alicePong))
                    .get(5, TimeUnit.SECONDS);
            WebSocket bobWs = bobHttp.newWebSocketBuilder()
                    .buildAsync(URI.create(wsBase + "/ws/chat"), textQueueListener(bobMsgs, null))
                    .get(5, TimeUnit.SECONDS);

            assertEquals("WELCOME:alice", aliceMsgs.poll(5, TimeUnit.SECONDS));
            assertEquals("WELCOME:bob", bobMsgs.poll(5, TimeUnit.SECONDS));

            // 5. Alice sends a fragmented message -> both Alice and Bob receive reassembled broadcast!
            aliceWs.sendText("Hello ", false).join();
            aliceWs.sendText("Bob!", true).join();
            assertEquals("alice:Hello Bob!", aliceMsgs.poll(5, TimeUnit.SECONDS));
            assertEquals("alice:Hello Bob!", bobMsgs.poll(5, TimeUnit.SECONDS));

            // 6. Ping -> automatic Pong echo
            aliceWs.sendPing(ByteBuffer.wrap("ping123".getBytes(StandardCharsets.UTF_8))).join();
            ByteBuffer pongData = alicePong.get(5, TimeUnit.SECONDS);
            assertEquals("ping123", StandardCharsets.UTF_8.decode(pongData).toString());

            // 7. Binary echo on /ws/bin
            CompletableFuture<byte[]> binEcho = new CompletableFuture<>();
            WebSocket binWs = anonClient.newWebSocketBuilder()
                    .buildAsync(URI.create(wsBase + "/ws/bin"), new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                            byte[] bytes = new byte[data.remaining()];
                            data.get(bytes);
                            binEcho.complete(bytes);
                            ws.request(1);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
            byte[] sample = {1, 2, 3, 42, (byte) 0xFF};
            binWs.sendBinary(ByteBuffer.wrap(sample), true).join();
            assertArrayEquals(sample, binEcho.get(5, TimeUnit.SECONDS));

            // 8. Clean close handshake
            aliceWs.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            bobWs.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            binWs.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @Timeout(20)
    void httpSecurityFilterChainGuardsWebSocketUpgradeWithoutManualHandshakeInterceptor() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", "com.cyecize.summer.security14.stateless");

        // Also register a temporary WebSocket endpoint on /protected-static/ws to verify SecurityFilterChain blocks it
        var wsReg = new com.cyecize.websocket.api.WebSocketHandlerRegistration(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
                session.sendText("ADMIN-ECHO:" + message.getPayload());
            }
        }, "/protected-static/ws");
        var registered = com.cyecize.websocket.registry.WebSocketEndpointRegistry.register(wsReg, "", null);
        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(
                0, config, com.cyecize.summer.security14.stateless.StatelessSecurityApp.class);
             HttpClient client = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .connectTimeout(Duration.ofSeconds(5))
                     .build()) {

            String wsUrl = "ws://127.0.0.1:" + server.getPort() + "/protected-static/ws";

            // 1. Unauthenticated upgrade -> 401 (blocked by SecurityFilterChain via ResourceAccessGuard!)
            ExecutionException anonEx = assertThrows(ExecutionException.class, () ->
                    client.newWebSocketBuilder()
                            .buildAsync(URI.create(wsUrl), new WebSocket.Listener() {})
                            .get(5, TimeUnit.SECONDS));
            assertInstanceOf(java.net.http.WebSocketHandshakeException.class, anonEx.getCause());
            assertEquals(401, ((java.net.http.WebSocketHandshakeException) anonEx.getCause()).getResponse().statusCode());

            // 2. ROLE_USER upgrade -> 403
            ExecutionException userEx = assertThrows(ExecutionException.class, () ->
                    client.newWebSocketBuilder()
                            .header("Authorization", "Bearer user-token")
                            .buildAsync(URI.create(wsUrl), new WebSocket.Listener() {})
                            .get(5, TimeUnit.SECONDS));
            assertInstanceOf(java.net.http.WebSocketHandshakeException.class, userEx.getCause());
            assertEquals(403, ((java.net.http.WebSocketHandshakeException) userEx.getCause()).getResponse().statusCode());

            // 3. ROLE_ADMIN upgrade -> 101 Switching Protocols + echo works!
            BlockingQueue<String> msgs = new LinkedBlockingQueue<>();
            WebSocket adminWs = client.newWebSocketBuilder()
                    .header("Authorization", "Bearer admin-token")
                    .buildAsync(URI.create(wsUrl), textQueueListener(msgs, null))
                    .get(5, TimeUnit.SECONDS);
            adminWs.sendText("ping-admin", true).join();
            assertEquals("ADMIN-ECHO:ping-admin", msgs.poll(5, TimeUnit.SECONDS));
            adminWs.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(5, TimeUnit.SECONDS);
        } finally {
            com.cyecize.websocket.registry.WebSocketEndpointRegistry.unregisterAll(registered);
        }
    }

    private static WebSocket.Listener textQueueListener(BlockingQueue<String> queue, CompletableFuture<ByteBuffer> pongFuture) {
        return new WebSocket.Listener() {
            private final StringBuilder acc = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                this.acc.append(data);
                if (last) {
                    queue.add(this.acc.toString());
                    this.acc.setLength(0);
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
                if (pongFuture != null) {
                    pongFuture.complete(message);
                }
                webSocket.request(1);
                return null;
            }
        };
    }
}
