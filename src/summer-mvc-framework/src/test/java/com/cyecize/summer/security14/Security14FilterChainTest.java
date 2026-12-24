package com.cyecize.summer.security14;

import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.embedded.EmbeddedServer;
import com.cyecize.javache.embedded.JavacheEmbedded;
import com.cyecize.summer.areas.security.config.AntPathMatcher;
import com.cyecize.summer.areas.security.config.CorsConfiguration;
import com.cyecize.summer.areas.security.crypto.BCryptPasswordEncoder;
import com.cyecize.summer.security14.stateful.StatefulSecurityApp;
import com.cyecize.summer.security14.stateless.StatelessSecurityApp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Security14FilterChainTest {

    @Test
    void bcryptAndAntPathMatcherWork() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        String hash = encoder.encode("my-password");
        assertNotEquals("my-password", hash);
        assertTrue(encoder.matches("my-password", hash));
        assertFalse(encoder.matches("wrong-password", hash));
        assertFalse(encoder.matches("my-password", "not-a-valid-hash"));

        assertTrue(AntPathMatcher.matches("/api/**", "/api/users/42"));
        assertTrue(AntPathMatcher.matches("/api/**", "/api"));
        assertTrue(AntPathMatcher.matches("/files/*.txt", "/files/readme.txt"));
        assertFalse(AntPathMatcher.matches("/files/*.txt", "/files/sub/readme.txt"));
        assertTrue(AntPathMatcher.matches("/v?/items", "/v1/items"));
        assertFalse(AntPathMatcher.matches("/v?/items", "/v10/items"));

        // Dot-segment canonicalization prevents bypassing prefix rules or default META-INF/application.properties deny
        assertTrue(AntPathMatcher.matches("/admin/**", "/./admin/secret.html"));
        assertTrue(AntPathMatcher.matches("/admin/**", "/public/../admin/secret.html"));
        assertTrue(AntPathMatcher.matches("/META-INF/**", "/public/../META-INF/MANIFEST.MF"));
        assertTrue(AntPathMatcher.matches("/application.properties", "/./application.properties"));
        assertEquals("/", AntPathMatcher.normalizePath("/a/b/../.."));

        // CORS wildcard + allowCredentials(true) must fail fast to prevent credentialed reflection
        CorsConfiguration badCors = new CorsConfiguration().allowedOrigins("*").allowCredentials(true);
        assertThrows(IllegalArgumentException.class, badCors::validate);
    }

    @Test
    @Timeout(30)
    void statelessSecurityFilterChainCorsStaticGuardAuthPrincipalAndServiceAopWork(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir.resolve("protected-static"));
        Files.writeString(tempDir.resolve("protected-static/data.txt"), "STATIC-ADMIN-FILE", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("application.properties"), "secret.key=NEVER_SERVE", StandardCharsets.UTF_8);

        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", StatelessSecurityApp.class.getPackageName());
        config.put(JavacheConfigValue.STATIC_RESOURCE_DIRS.name(), tempDir.toAbsolutePath().toString());
        // Intentionally make Toyote run BEFORE Broccolina to prove ResourceAccessGuard protects static files regardless of order!
        config.put(JavacheConfigValue.TOYOTE_RESOURCE_HANDLER_ORDER.name(), 1);
        config.put(JavacheConfigValue.BROCCOLINA_SOLET_DISPATCHER_ORDER.name(), 2);

        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, StatelessSecurityApp.class)) {
            int port = server.getPort();
            String baseUrl = "http://127.0.0.1:" + port;
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            // 1. Public endpoint succeeds, includes security headers, and emits ZERO session cookies in STATELESS mode
            HttpResponse<String> pub = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/public")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, pub.statusCode());
            assertEquals("public-ok", pub.body());
            assertEquals("nosniff", pub.headers().firstValue("X-Content-Type-Options").orElse(null));
            assertEquals("DENY", pub.headers().firstValue("X-Frame-Options").orElse(null));
            assertTrue(pub.headers().allValues("Set-Cookie").isEmpty(),
                    "STATELESS SecurityFilterChain must never emit Set-Cookie");

            // 2. CORS preflight OPTIONS returns 204 with CORS headers
            HttpResponse<String> preflight = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/me"))
                            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                            .header("Origin", "https://frontend.example")
                            .header("Access-Control-Request-Method", "GET")
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(204, preflight.statusCode());
            assertEquals("https://frontend.example",
                    preflight.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
            assertEquals("true",
                    preflight.headers().firstValue("Access-Control-Allow-Credentials").orElse(null));

            // 3. Unauthenticated request hits custom JSON 401 AuthenticationEntryPoint
            HttpResponse<String> unauth = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/me")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, unauth.statusCode());
            assertEquals("{\"error\":\"custom-401\"}", unauth.body());

            // 4. Bearer user-token injects @AuthenticationPrincipal and attaches CORS response header
            HttpResponse<String> meUser = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/me"))
                            .header("Authorization", "Bearer user-token")
                            .header("Origin", "https://frontend.example")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, meUser.statusCode());
            assertEquals("me:alice", meUser.body());
            assertEquals("https://frontend.example",
                    meUser.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
            assertTrue(meUser.headers().allValues("Set-Cookie").isEmpty());

            // 5. Service-layer @PreAuthorize(roles = {"ADMIN"}) AOP rejects ROLE_USER and allows ROLE_ADMIN
            HttpResponse<String> serviceAsUser = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/service-secret"))
                            .header("Authorization", "Bearer user-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, serviceAsUser.statusCode());
            assertTrue(serviceAsUser.body().startsWith("SERVICE-DENIED:"),
                    "Expected service-layer AOP UnauthorizedException, got: " + serviceAsUser.body());

            HttpResponse<String> serviceAsAdmin = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateless/service-secret"))
                            .header("Authorization", "Bearer admin-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, serviceAsAdmin.statusCode());
            assertEquals("DOMAIN-ADMIN-SECRET", serviceAsAdmin.body());

            // 6. Toyote static file /protected-static/data.txt protected by SecurityFilterChain via ResourceAccessGuard!
            HttpResponse<String> staticAnon = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/protected-static/data.txt")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, staticAnon.statusCode());
            assertEquals("{\"error\":\"custom-401\"}", staticAnon.body());

            HttpResponse<String> staticUser = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/protected-static/data.txt"))
                            .header("Authorization", "Bearer user-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, staticUser.statusCode());
            assertEquals("{\"error\":\"custom-403\"}", staticUser.body());

            HttpResponse<String> staticAdmin = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/protected-static/data.txt"))
                            .header("Authorization", "Bearer admin-token")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, staticAdmin.statusCode());
            assertEquals("STATIC-ADMIN-FILE", staticAdmin.body());

            // 7. Dot-segment requests over raw TCP must NOT bypass static resource guard or default application.properties deny
            assertTrue(sendRawHttpGet("127.0.0.1", port, "/./protected-static/data.txt").startsWith("HTTP/1.1 401"));
            assertTrue(sendRawHttpGet("127.0.0.1", port, "/public/../protected-static/data.txt").startsWith("HTTP/1.1 401"));
            assertTrue(sendRawHttpGet("127.0.0.1", port, "/./application.properties").startsWith("HTTP/1.1 401"));
            assertTrue(sendRawHttpGet("127.0.0.1", port, "/../application.properties").startsWith("HTTP/1.1 400"));

            // 8. HEAD request must NOT bypass HttpMethod.GET-scoped security rule while falling back to @GetMapping
            HttpResponse<String> headAnon = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-get-only-admin"))
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, headAnon.statusCode());

            HttpResponse<String> headUser = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-get-only-admin"))
                            .header("Authorization", "Bearer user-token")
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, headUser.statusCode());

            HttpResponse<String> headAdmin = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-get-only-admin"))
                            .header("Authorization", "Bearer admin-token")
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, headAdmin.statusCode());
            assertEquals("", headAdmin.body());
        }
    }

    private static String sendRawHttpGet(String host, int port, String rawPath) throws Exception {
        try (java.net.Socket socket = new java.net.Socket(host, port)) {
            socket.setSoTimeout(5000);
            String req = "GET " + rawPath + " HTTP/1.1\r\nHost: " + host + ":" + port + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(req.getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @Timeout(30)
    void statefulHttpBasicCsrfSessionRotationAndLogoutWork() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", StatefulSecurityApp.class.getPackageName());

        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, StatefulSecurityApp.class)) {
            int port = server.getPort();
            String baseUrl = "http://127.0.0.1:" + port;

            // A. HTTP Basic with BCryptPasswordEncoder (stateless-style client without cookies)
            HttpClient basicClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            String goodBasic = "Basic " + Base64.getEncoder().encodeToString("admin:s3cr3t".getBytes(StandardCharsets.UTF_8));
            String badBasic = "Basic " + Base64.getEncoder().encodeToString("admin:wrong".getBytes(StandardCharsets.UTF_8));

            HttpResponse<String> badAuth = basicClient.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/me"))
                            .header("Authorization", badBasic)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, badAuth.statusCode());

            HttpResponse<String> goodAuth = basicClient.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/me"))
                            .header("Authorization", goodBasic)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, goodAuth.statusCode());
            assertEquals("me:admin", goodAuth.body());

            // B. Stateful browser client with CookieManager: CSRF + Session Fixation Rotation + Logout
            CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            HttpClient browser = HttpClient.newBuilder()
                    .cookieHandler(cookieManager)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            // 1. Initial GET /sec14-stateful/public issues XSRF-TOKEN cookie, but NO session cookie yet
            HttpResponse<String> initGet = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/public")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, initGet.statusCode());
            String xsrfToken = findCookieValue(cookieManager, "XSRF-TOKEN");
            assertNotNull(xsrfToken, "Expected XSRF-TOKEN cookie on safe GET request");
            assertNull(findCookieValue(cookieManager, "JAVACHE_SESSION_ID"),
                    "Unauthenticated GET must not create a session cookie");

            // 2. Seed an anonymous session, then login via Principal.login() -> session ID MUST rotate!
            HttpResponse<String> seed = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/seed-session"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, seed.statusCode());
            String preLoginSessionId = findCookieValue(cookieManager, "JAVACHE_SESSION_ID");
            assertNotNull(preLoginSessionId, "Expected session cookie after setting session attribute");

            HttpResponse<String> login = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/session-login"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, login.statusCode());
            String postLoginSessionId = findCookieValue(cookieManager, "JAVACHE_SESSION_ID");
            assertNotNull(postLoginSessionId);
            assertNotEquals(preLoginSessionId, postLoginSessionId,
                    "Principal.login() must rotate JAVACHE_SESSION_ID to prevent Session Fixation");

            // 3. Authenticated GET /sec14-stateful/me works using rotated session
            HttpResponse<String> meSession = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/me")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, meSession.statusCode());
            assertEquals("me:statefulUser", meSession.body());

            // 4. POST /sec14-stateful/state-change WITHOUT X-XSRF-TOKEN is rejected with 403 by CsrfSecurityFilter
            HttpResponse<String> noCsrf = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/state-change"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, noCsrf.statusCode());

            // 5. POST /sec14-stateful/state-change WITH matching X-XSRF-TOKEN succeeds with 200
            HttpResponse<String> withCsrf = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/state-change"))
                            .header("X-XSRF-TOKEN", xsrfToken)
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, withCsrf.statusCode());
            assertEquals("mutated", withCsrf.body());

            // 6. POST /sec14-stateful/logout WITHOUT CSRF token is rejected with 403 (prevents logout CSRF)
            HttpResponse<String> logoutNoCsrf = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/logout"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, logoutNoCsrf.statusCode());

            // 7. POST /sec14-stateful/logout WITH CSRF token invalidates session, expires cookie, redirects to /sec14-stateful/public
            HttpResponse<String> logout = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/logout"))
                            .header("X-XSRF-TOKEN", xsrfToken)
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(303, logout.statusCode());
            assertEquals("/sec14-stateful/public", logout.headers().firstValue("Location").orElse(null));
            List<String> setCookies = logout.headers().allValues("Set-Cookie");
            assertTrue(setCookies.stream().anyMatch(c -> c.startsWith("JAVACHE_SESSION_ID=") && c.contains("Max-Age=0")),
                    "Expected expired JAVACHE_SESSION_ID cookie on logout, got: " + setCookies);

            // 8. Subsequent GET /sec14-stateful/me is now rejected with 401 (even if old session ID were replayed)
            HttpResponse<String> afterLogout = browser.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/me")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, afterLogout.statusCode());

            HttpResponse<String> replayOldSession = basicClient.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/me"))
                            .header("Cookie", "JAVACHE_SESSION_ID=" + postLoginSessionId)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, replayOldSession.statusCode(),
                    "Replaying invalidated session cookie after logout must fail");

            // 9. Behind TLS reverse proxy (X-Forwarded-Proto: https), both XSRF-TOKEN and JAVACHE_SESSION_ID include Secure
            HttpResponse<String> httpsGet = basicClient.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/public"))
                            .header("X-Forwarded-Proto", "https")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, httpsGet.statusCode());
            assertTrue(httpsGet.headers().allValues("Set-Cookie").stream()
                            .anyMatch(c -> c.startsWith("XSRF-TOKEN=") && c.contains("Secure")),
                    "XSRF-TOKEN must include Secure when X-Forwarded-Proto: https");

            HttpResponse<String> httpsLogin = basicClient.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/sec14-stateful/session-login"))
                            .header("X-Forwarded-Proto", "https")
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, httpsLogin.statusCode());
            assertTrue(httpsLogin.headers().allValues("Set-Cookie").stream()
                            .anyMatch(c -> c.startsWith("JAVACHE_SESSION_ID=") && c.contains("Secure") && c.contains("HttpOnly")),
                    "JAVACHE_SESSION_ID must include Secure and HttpOnly when X-Forwarded-Proto: https");
        }
    }

    private static String findCookieValue(CookieManager manager, String name) {
        return manager.getCookieStore().getCookies().stream()
                .filter(c -> name.equals(c.getName()) && !c.hasExpired() && c.getValue() != null && !c.getValue().isEmpty())
                .map(HttpCookie::getValue)
                .findFirst()
                .orElse(null);
    }
}
