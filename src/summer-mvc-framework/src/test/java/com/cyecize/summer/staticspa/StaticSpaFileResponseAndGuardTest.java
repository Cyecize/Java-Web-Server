package com.cyecize.summer.staticspa;

import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.embedded.EmbeddedServer;
import com.cyecize.javache.embedded.JavacheEmbedded;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.security.confighandlers.ThrowUnauthorizedExceptionHandler;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.security.models.SecurityConfig;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.RequestParam;
import com.cyecize.summer.common.models.FileResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live end-to-end verification of:
 * 1. Native SPA fallback (Angular/React routes -> index.html; /api/* & missing .js -> real 404)
 * 2. Static file ETag/304, Range/206, and gzip compression
 * 3. Native Summer FileResponse (UTF-8 RFC 5987 Content-Disposition, Range/206/416, chunked stream)
 * 4. Toyote ResourceAccessGuard protecting static files under default handler order (Toyote=1, Broccolina=2)
 */
class StaticSpaFileResponseAndGuardTest {

    static volatile Path DOWNLOAD_FILE_PATH;

    @WebSolet("/*")
    public static class SpaAndFilesTestSolet extends DispatcherSolet {
        @Override
        protected void configureIoC(com.cyecize.ioc.config.MagicConfiguration configuration) {
            // Register SecurityConfig ONLY for this test solet (does not affect other test solets!)
            configuration.scanning().addServiceRegistrar((scanned, registry, cfg) -> {
                final SecurityConfig securityConfig = new SecurityConfig()
                        .addSecuredArea(new com.cyecize.summer.areas.security.models.SecuredArea("/secret", "ROLE_ADMIN"))
                        .setNotLoggedInHandler(new ThrowUnauthorizedExceptionHandler())
                        .setNotPrivilegedHandler(new ThrowUnauthorizedExceptionHandler());
                registry.registerInstance(SecurityConfig.class, securityConfig);
            });
        }
    }

    public record Role(String authority) implements GrantedAuthority {
        @Override public String getAuthority() { return this.authority; }
    }

    public record TestUser(String username, List<GrantedAuthority> roles) implements UserDetails {
        @Override public String getUsername() { return this.username; }
        @Override public String getPassword() { return ""; }
        @Override public Collection<GrantedAuthority> getAuthorities() { return this.roles; }
    }

    @RestController
    public static class FilesAndAuthTestController {

        private final Principal principal;

        @Autowired
        public FilesAndAuthTestController(Principal principal) {
            this.principal = principal;
        }

        @GetMapping("/test-auth/login")
        public String login(@RequestParam("role") String role) {
            this.principal.setUser(new TestUser("tester", List.of(new Role(role))));
            return "logged-in:" + role;
        }

        @GetMapping("/files/download")
        public FileResponse download() {
            return FileResponse.download(DOWNLOAD_FILE_PATH, "документ report.txt");
        }

        @GetMapping("/files/stream")
        public FileResponse stream() {
            byte[] payload = "streamed-chunked-data-12345".getBytes(StandardCharsets.UTF_8);
            return FileResponse.stream(new ByteArrayInputStream(payload), "live.bin", "application/octet-stream");
        }
    }

    @Test
    @Timeout(20)
    void spaFallbackStaticOptimizationsFileResponseAndResourceGuardWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        // Prepare static directory with index.html, >1KB bundle.js, and /secret/payroll.txt
        Files.writeString(tempDir.resolve("index.html"), "<html><body>ANGULAR-SPA-ROOT</body></html>", StandardCharsets.UTF_8);
        String jsContent = "// bundle\n" + "console.log('hello javache 1.4');\n".repeat(80);
        Files.writeString(tempDir.resolve("bundle.js"), jsContent, StandardCharsets.UTF_8);
        Files.createDirectories(tempDir.resolve("secret"));
        Files.writeString(tempDir.resolve("secret/payroll.txt"), "TOP-SECRET-PAYROLL", StandardCharsets.UTF_8);

        DOWNLOAD_FILE_PATH = tempDir.resolve("sample.txt");
        Files.writeString(DOWNLOAD_FILE_PATH, "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ", StandardCharsets.UTF_8);

        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", "com.cyecize.summer.staticspa");
        config.put(JavacheConfigValue.SPA_ENABLED.name(), true);
        config.put(JavacheConfigValue.SPA_INDEX_FILE.name(), "/index.html");
        config.put(JavacheConfigValue.SPA_EXCLUDE_PREFIXES.name(), "/api,/ws");
        config.put(JavacheConfigValue.STATIC_RESOURCE_DIRS.name(), tempDir.toAbsolutePath().toString());
        // Explicitly keep default handler order: Toyote (1) runs BEFORE Broccolina (2)!
        config.put(JavacheConfigValue.TOYOTE_RESOURCE_HANDLER_ORDER.name(), 1);
        config.put(JavacheConfigValue.BROCCOLINA_SOLET_DISPATCHER_ORDER.name(), 2);

        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, StaticSpaFileResponseAndGuardTest.class);
             HttpClient anonClient = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .connectTimeout(Duration.ofSeconds(5))
                     .build();
             HttpClient userClient = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                     .build();
             HttpClient adminClient = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                     .build()) {

            String base = "http://127.0.0.1:" + server.getPort();

            // 1. Directory index "/" and client-side SPA route "/orders/details/99" serve index.html
            HttpResponse<String> rootResp = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, rootResp.statusCode());
            assertTrue(rootResp.body().contains("ANGULAR-SPA-ROOT"));

            HttpResponse<String> spaRoute = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/orders/details/99")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, spaRoute.statusCode());
            assertTrue(spaRoute.body().contains("ANGULAR-SPA-ROOT"));

            // 2. Excluded prefix /api/unknown and missing asset /chunk.js must NOT serve index.html
            HttpResponse<String> missingAsset = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/missing-chunk.js")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missingAsset.statusCode());
            assertFalse(missingAsset.body().contains("ANGULAR-SPA-ROOT"));

            HttpResponse<String> apiUnknown = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/does-not-exist")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertNotEquals(200, apiUnknown.statusCode());
            assertFalse(apiUnknown.body().contains("ANGULAR-SPA-ROOT"));

            // 3. Static gzip + ETag + 304 Not Modified + Range 206
            HttpResponse<byte[]> gzipResp = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/bundle.js"))
                            .header("Accept-Encoding", "gzip")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, gzipResp.statusCode());
            assertEquals("gzip", gzipResp.headers().firstValue("Content-Encoding").orElse(null));
            String etag = gzipResp.headers().firstValue("ETag").orElse(null);
            assertNotNull(etag);
            try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(gzipResp.body()))) {
                assertEquals(jsContent, new String(gis.readAllBytes(), StandardCharsets.UTF_8));
            }

            HttpResponse<String> notMod = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/bundle.js"))
                            .header("If-None-Match", etag)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(304, notMod.statusCode());
            assertEquals("", notMod.body());

            HttpResponse<String> staticRange = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/bundle.js"))
                            .header("Range", "bytes=0-8")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(206, staticRange.statusCode());
            assertEquals("// bundle", staticRange.body());

            // 4. Native Summer FileResponse: UTF-8 RFC 5987 Content-Disposition, Range 206, 416, and chunked stream
            HttpResponse<String> fullDl = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/files/download")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, fullDl.statusCode());
            assertEquals("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ", fullDl.body());
            String cd = fullDl.headers().firstValue("Content-Disposition").orElse("");
            assertTrue(cd.startsWith("attachment;"), "Expected attachment Content-Disposition: " + cd);
            assertTrue(cd.contains("filename*=UTF-8''"), "Expected RFC 5987 UTF-8 filename*: " + cd);

            HttpResponse<String> rangeDl = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/files/download"))
                            .header("Range", "bytes=10-15")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(206, rangeDl.statusCode());
            assertEquals("bytes 10-15/36", rangeDl.headers().firstValue("Content-Range").orElse(null));
            assertEquals("ABCDEF", rangeDl.body());

            HttpResponse<String> badRange = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/files/download"))
                            .header("Range", "bytes=9999-")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(416, badRange.statusCode());

            HttpResponse<String> streamed = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/files/stream")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, streamed.statusCode());
            assertEquals("streamed-chunked-data-12345", streamed.body());

            // 5. ResourceAccessGuard protects /secret/payroll.txt EVEN THOUGH Toyote order (1) < Broccolina order (2)!
            HttpResponse<String> anonSecret = anonClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/secret/payroll.txt")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, anonSecret.statusCode(), "Anonymous user must be blocked from protected static file");
            assertFalse(anonSecret.body().contains("TOP-SECRET-PAYROLL"));

            // Login as ROLE_USER -> still 403 Forbidden
            assertEquals(200, userClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/test-auth/login?role=ROLE_USER")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            HttpResponse<String> userSecret = userClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/secret/payroll.txt")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, userSecret.statusCode(), "Non-admin user must be forbidden from protected static file");
            assertFalse(userSecret.body().contains("TOP-SECRET-PAYROLL"));

            // Login as ROLE_ADMIN -> 200 OK with static file content!
            assertEquals(200, adminClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/test-auth/login?role=ROLE_ADMIN")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            HttpResponse<String> adminSecret = adminClient.send(
                    HttpRequest.newBuilder(URI.create(base + "/secret/payroll.txt")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, adminSecret.statusCode());
            assertEquals("TOP-SECRET-PAYROLL", adminSecret.body());
        }
    }
}
