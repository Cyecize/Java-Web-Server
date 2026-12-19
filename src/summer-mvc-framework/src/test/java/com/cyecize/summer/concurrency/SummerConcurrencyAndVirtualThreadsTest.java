package com.cyecize.summer.concurrency;

import com.cyecize.javache.embedded.EmbeddedServer;
import com.cyecize.javache.embedded.JavacheEmbedded;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.validation.annotations.Valid;
import com.cyecize.summer.areas.validation.constraints.Max;
import com.cyecize.summer.areas.validation.constraints.Min;
import com.cyecize.summer.areas.validation.interfaces.BindingResult;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.Controller;
import com.cyecize.summer.common.annotations.PreDestroy;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.PostMapping;
import com.cyecize.summer.common.annotations.routing.RequestParam;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.common.models.Model;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live end-to-end proof test verifying:
 * 1. Removing {@code synchronized} from {@link DispatcherSolet#service} allows fast requests
 *    to finish immediately while a slow request sleeps on its own Java 25 Virtual Thread.
 * 2. Thread-local {@code RequestContext} isolates {@code HttpSoletRequest}, {@code Principal},
 *    {@code Model}, and {@code ServiceLifeSpan.REQUEST} beans with zero cross-request leakage.
 * 3. {@code ServiceLifeSpan.SESSION} beans are isolated per {@code HttpSession} under concurrency.
 * 4. Stateful {@code ConstraintValidator}s (@Min/@Max) are thread-safe under parallel validation.
 * 5. {@link EmbeddedServer#stop()} invokes {@code @PreDestroy} cleanly.
 */
class SummerConcurrencyAndVirtualThreadsTest {

    static final CountDownLatch SLOW_REQUEST_ENTERED = new CountDownLatch(1);
    static final AtomicBoolean PRE_DESTROY_CALLED = new AtomicBoolean(false);

    @WebSolet("/*")
    public static class ConcurrencyTestSolet extends DispatcherSolet {
    }

    @Component(lifespan = ServiceLifeSpan.REQUEST)
    public static class RequestScopedTracker {
        private String tag;

        public String getTag() {
            return this.tag;
        }

        public void setTag(String tag) {
            this.tag = tag;
        }
    }

    @Component(lifespan = ServiceLifeSpan.SESSION)
    public static class SessionScopedCounter {
        private final AtomicInteger count = new AtomicInteger(0);
        private volatile String owner;

        public int incrementAndGet(String requestedOwner) {
            if (this.owner == null) {
                this.owner = requestedOwner;
            }
            return this.count.incrementAndGet();
        }

        public String getOwner() {
            return this.owner;
        }
    }

    @Component
    public static class LifecycleBean {
        @PreDestroy
        public void onShutdown() {
            PRE_DESTROY_CALLED.set(true);
        }
    }

    public static class NumberBindingModel {
        @Min(value = 10, message = "too-small")
        @Max(value = 20, message = "too-large")
        private Integer value;

        public Integer getValue() {
            return this.value;
        }

        public void setValue(Integer value) {
            this.value = value;
        }
    }

    public record SimpleUser(String username) implements UserDetails {
        @Override public String getUsername() { return this.username; }
        @Override public String getPassword() { return ""; }
        @Override public Collection<GrantedAuthority> getAuthorities() { return List.of(); }
    }

    @Controller
    public static class ConcurrencyTestController {

        private final RequestScopedTracker tracker;
        private final SessionScopedCounter sessionCounter;
        private final HttpSoletRequest requestProxy;
        private final Principal principal;
        private final Model modelProxy;

        @Autowired
        public ConcurrencyTestController(RequestScopedTracker tracker,
                                         SessionScopedCounter sessionCounter,
                                         HttpSoletRequest requestProxy,
                                         Principal principal,
                                         Model modelProxy) {
            this.tracker = tracker;
            this.sessionCounter = sessionCounter;
            this.requestProxy = requestProxy;
            this.principal = principal;
            this.modelProxy = modelProxy;
        }

        @GetMapping("/slow")
        public String slow(@RequestParam("id") String id, @RequestParam("sleepMs") int sleepMs) throws InterruptedException {
            this.tracker.setTag(id);
            this.modelProxy.addAttribute("id", id);
            this.principal.setUser(new SimpleUser(id));
            SLOW_REQUEST_ENTERED.countDown();

            Thread.sleep(sleepMs);

            final boolean isVirtual = Thread.currentThread().isVirtual();
            final String tagAfter = this.tracker.getTag();
            final String queryAfter = this.requestProxy.getQueryParam("id");
            final String modelAfter = String.valueOf(this.modelProxy.getAttribute("id"));
            final String userAfter = this.principal.isUserPresent() ? this.principal.getUser().getUsername() : "null";

            // Clear user before returning so slow session doesn't keep it unnecessarily
            this.principal.logout();

            return "slow:" + id
                    + "|tag=" + tagAfter
                    + "|q=" + queryAfter
                    + "|m=" + modelAfter
                    + "|u=" + userAfter
                    + "|vt=" + isVirtual;
        }

        @GetMapping("/fast")
        public String fast(@RequestParam("id") String id) throws InterruptedException {
            this.tracker.setTag(id);
            this.modelProxy.addAttribute("id", id);
            Thread.sleep(15);
            final String tagAfter = this.tracker.getTag();
            final String queryAfter = this.requestProxy.getQueryParam("id");
            final String modelAfter = String.valueOf(this.modelProxy.getAttribute("id"));
            final String user = this.principal.isUserPresent() ? this.principal.getUser().getUsername() : "none";
            return "fast:" + id + "|tag=" + tagAfter + "|q=" + queryAfter + "|m=" + modelAfter + "|u=" + user;
        }

        @GetMapping("/session")
        public String session(@RequestParam("owner") String owner) {
            final int n = this.sessionCounter.incrementAndGet(owner);
            return this.sessionCounter.getOwner() + ":" + n;
        }

        @PostMapping("/validate")
        public String validate(@Valid NumberBindingModel model, BindingResult bindingResult) {
            return bindingResult.hasErrors()
                    ? "INVALID:" + bindingResult.getErrors().get(0).getMessage()
                    : "VALID:" + model.getValue();
        }

        @PostMapping("/same-session-login")
        public String sameSessionLogin(@RequestParam("user") String user) {
            this.principal.setUser(new SimpleUser(user));
            return "logged:" + user;
        }

        @GetMapping("/same-session-slow")
        public String sameSessionSlow() throws InterruptedException {
            final String seen = this.principal.isUserPresent() ? this.principal.getUser().getUsername() : "none";
            Thread.sleep(350);
            return "slow-saw:" + seen;
        }

        @PostMapping("/same-session-mutate")
        public String sameSessionMutate(@RequestParam("user") String newUser,
                                        com.cyecize.summer.common.models.RedirectAttributes redirectAttributes) {
            this.principal.setUser(new SimpleUser(newUser));
            redirectAttributes.addAttribute("flashMsg", "preserved");
            return "mutated:" + newUser;
        }

        @GetMapping("/same-session-check")
        public String sameSessionCheck() {
            final String user = this.principal.isUserPresent() ? this.principal.getUser().getUsername() : "none";
            final Object flash = this.modelProxy.getAttribute("flashMsg");
            return "user=" + user + "|flash=" + flash;
        }
    }

    @Test
    @Timeout(20)
    void concurrentRequestsDoNotBlockAndMaintainCompleteScopeAndContextIsolation() throws Exception {
        PRE_DESTROY_CALLED.set(false);

        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", "com.cyecize.summer.concurrency");

        EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, SummerConcurrencyAndVirtualThreadsTest.class);
        try {
            int port = server.getPort();
            assertTrue(port > 0, "Ephemeral server port must be bound");

            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            // 1. Launch slow request (1500ms sleep inside DispatcherSolet.service)
            CompletableFuture<HttpResponse<String>> slowFuture = client.sendAsync(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow?id=slowUser&sleepMs=1500"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );

            assertTrue(SLOW_REQUEST_ENTERED.await(5, TimeUnit.SECONDS), "Slow request must enter controller");

            // 2. While slow request is sleeping, fire 16 concurrent fast requests
            long fastStartNanos = System.nanoTime();
            List<CompletableFuture<HttpResponse<String>>> fastFutures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                String id = "fast-" + i;
                fastFutures.add(client.sendAsync(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/fast?id=" + id))
                                .GET().build(),
                        HttpResponse.BodyHandlers.ofString()
                ));
            }

            for (int i = 0; i < fastFutures.size(); i++) {
                HttpResponse<String> resp = fastFutures.get(i).get(5, TimeUnit.SECONDS);
                String id = "fast-" + i;
                assertEquals(200, resp.statusCode());
                assertEquals("fast:" + id + "|tag=" + id + "|q=" + id + "|m=" + id + "|u=none", resp.body(),
                        "Zero request-scope or security-context bleed allowed across concurrent virtual threads");
            }
            long fastElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - fastStartNanos);
            assertTrue(fastElapsedMs < 1100,
                    "All 16 fast requests must finish while slow 1500ms request is still sleeping (took " + fastElapsedMs + "ms)");

            // Verify slow request completes intact on a virtual thread
            HttpResponse<String> slowResp = slowFuture.get(5, TimeUnit.SECONDS);
            assertEquals(200, slowResp.statusCode());
            assertEquals("slow:slowUser|tag=slowUser|q=slowUser|m=slowUser|u=slowUser|vt=true", slowResp.body());

            // 3. Separate user sessions (Alice vs Bob) using SESSION-scoped bean concurrently
            HttpClient aliceClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .build();
            HttpClient bobClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .build();

            // Prime sessions first so each client obtains its JAVACHE_SESSION_ID cookie
            assertEquals("alice:1", aliceClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=alice")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertEquals("bob:1", bobClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=bob")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());

            List<CompletableFuture<String>> sessionResults = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                sessionResults.add(aliceClient.sendAsync(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=alice")).GET().build(),
                        HttpResponse.BodyHandlers.ofString()).thenApply(HttpResponse::body));
                sessionResults.add(bobClient.sendAsync(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=bob")).GET().build(),
                        HttpResponse.BodyHandlers.ofString()).thenApply(HttpResponse::body));
            }
            for (int i = 0; i < sessionResults.size(); i++) {
                String res = sessionResults.get(i).get(5, TimeUnit.SECONDS);
                String expectedPrefix = (i % 2 == 0) ? "alice:" : "bob:";
                assertTrue(res.startsWith(expectedPrefix), "Session bean leaked across users: " + res);
            }
            assertEquals("alice:6", aliceClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=alice")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertEquals("bob:6", bobClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/session?owner=bob")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());

            // 4. Concurrent stateful ConstraintValidator stress test (@Min/@Max)
            List<CompletableFuture<String>> validationFutures = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                int val = (i % 3 == 0) ? 15 : (i % 3 == 1 ? 5 : 25);
                validationFutures.add(client.sendAsync(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/validate"))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(HttpRequest.BodyPublishers.ofString("value=" + val))
                                .build(),
                        HttpResponse.BodyHandlers.ofString()
                ).thenApply(HttpResponse::body));
            }
            for (int i = 0; i < validationFutures.size(); i++) {
                String res = validationFutures.get(i).get(5, TimeUnit.SECONDS);
                if (i % 3 == 0) {
                    assertEquals("VALID:15", res);
                } else if (i % 3 == 1) {
                    assertEquals("INVALID:too-small", res);
                } else {
                    assertEquals("INVALID:too-large", res);
                }
            }

            // 5. Same-session concurrent race: slow GET must NOT clobber concurrent Principal update or flash RedirectAttributes!
            HttpClient sameSessionClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                    .build();
            assertEquals("logged:oldUser", sameSessionClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/same-session-login?user=oldUser"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString()).body());

            CompletableFuture<HttpResponse<String>> sameSessionSlow = sameSessionClient.sendAsync(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/same-session-slow")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            Thread.sleep(60);
            assertEquals("mutated:promotedAdmin", sameSessionClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/same-session-mutate?user=promotedAdmin"))
                            .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            assertEquals("slow-saw:oldUser", sameSessionSlow.get(5, TimeUnit.SECONDS).body());

            // Slow GET finished AFTER mutate; promotedAdmin and flashMsg MUST survive intact!
            assertEquals("user=promotedAdmin|flash=preserved", sameSessionClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/same-session-check")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            // Flash attribute is consumed once
            assertEquals("user=promotedAdmin|flash=null", sameSessionClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/same-session-check")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
        } finally {
            server.stop();
        }

        // 5. Graceful shutdown must invoke @PreDestroy on Summer beans
        assertTrue(PRE_DESTROY_CALLED.get(), "@PreDestroy must execute on EmbeddedServer.stop()");
    }
}
