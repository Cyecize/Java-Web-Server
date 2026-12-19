package com.cyecize.summer.integrations;

import com.cyecize.http.HttpStatus;
import com.cyecize.javache.embedded.EmbeddedServer;
import com.cyecize.javache.embedded.JavacheEmbedded;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.routing.exceptions.ViewNotFoundException;
import com.cyecize.summer.areas.template.services.TemplateRenderingService;
import com.cyecize.summer.areas.validation.annotations.Valid;
import com.cyecize.summer.areas.validation.constraints.Min;
import com.cyecize.summer.areas.validation.constraints.NotEmpty;
import com.cyecize.summer.areas.validation.interfaces.BindingResult;
import com.cyecize.summer.common.annotations.Async;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.EnableAsync;
import com.cyecize.summer.common.annotations.EnableMapStruct;
import com.cyecize.summer.common.annotations.EnableScheduling;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.Scheduled;
import com.cyecize.summer.common.annotations.Service;
import com.cyecize.summer.common.annotations.routing.CookieValue;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.PathVariable;
import com.cyecize.summer.common.annotations.routing.PostMapping;
import com.cyecize.summer.common.annotations.routing.RequestBody;
import com.cyecize.summer.common.annotations.routing.RequestHeader;
import com.cyecize.summer.common.annotations.routing.RequestMapping;
import com.cyecize.summer.common.annotations.routing.RequestParam;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.common.models.ResponseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies 1.4 Summer REST ergonomics (@RestController, ResponseEntity, @RequestBody,
 * @RequestHeader, @CookieValue, param validation, {user_id}, {*filepath}, inherited routes,
 * JavaTimeModule, HEAD fallback), pluggable TemplateRenderingService, and @EnableMapStruct
 * (with Lombok on Java 25!), @EnableAsync (Virtual Threads), and @EnableScheduling.
 */
class SummerRestAndIntegrationsTest {

    static final AtomicInteger SCHEDULED_TICKS = new AtomicInteger(0);

    @WebSolet("/*")
    @EnableMapStruct
    @EnableAsync
    @EnableScheduling
    public static class RestAndIntegrationsSolet extends DispatcherSolet {
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateItemDto {
        @NotEmpty(message = "name-required")
        private String name;
        private LocalDate createdOn;
    }

    @Service
    public static class AsyncWorkService {
        @Async
        public CompletableFuture<String> computeAsync(String input) {
            return CompletableFuture.completedFuture(input + ":vt=" + Thread.currentThread().isVirtual());
        }
    }

    @Service
    public static class ScheduledWorkService {
        @Scheduled(fixedRate = 40, initialDelay = 10)
        public void tick() {
            SCHEDULED_TICKS.incrementAndGet();
        }
    }

    public abstract static class BaseApiController {
        @GetMapping("/inherited-ping")
        public ResponseEntity<String> inheritedPing() {
            return ResponseEntity.ok().header("X-Inherited", "yes").body("pong");
        }
    }

    @RestController
    @RequestMapping("/rest")
    public static class DemoRestController extends BaseApiController {

        private final MapStructTestFixtures.PersonMapper personMapper;
        private final MapStructTestFixtures.SimplePersonMapper simpleMapper;
        private final AsyncWorkService asyncWorkService;

        @Autowired
        public DemoRestController(MapStructTestFixtures.PersonMapper personMapper,
                                  MapStructTestFixtures.SimplePersonMapper simpleMapper,
                                  AsyncWorkService asyncWorkService) {
            this.personMapper = personMapper;
            this.simpleMapper = simpleMapper;
            this.asyncWorkService = asyncWorkService;
        }

        @GetMapping("/literal-string")
        public String literalString() {
            // @RestController must NOT interpret 'redirect:' or 'template:' as view commands
            return "redirect:/not-a-redirect";
        }

        @PostMapping("/items")
        public ResponseEntity<Object> createItem(@RequestBody @Valid CreateItemDto dto,
                                                 @RequestHeader("X-Client-Id") String clientId,
                                                 @CookieValue(value = "theme", defaultValue = "dark") String theme,
                                                 BindingResult bindingResult) {
            if (bindingResult.hasErrors()) {
                return ResponseEntity.badRequest().body(Map.of("error", bindingResult.getErrors().get(0).getMessage()));
            }
            return ResponseEntity.created("/rest/items/1", Map.of(
                    "name", dto.getName(),
                    "createdOn", dto.getCreatedOn(),
                    "clientId", clientId,
                    "theme", theme
            ));
        }

        @PostMapping("/batch")
        public List<String> batch(@RequestBody List<CreateItemDto> items) {
            return items.stream().map(CreateItemDto::getName).toList();
        }

        @GetMapping("/users/{user_id}/files/{*filepath}")
        public Map<String, Object> wildcardRoute(@PathVariable("user_id") int userId,
                                                 @PathVariable("filepath") String filepath,
                                                 @RequestParam(value = "page", defaultValue = "1") @Min(value = 1, message = "min-page") int page,
                                                 BindingResult br) {
            return Map.of(
                    "userId", userId,
                    "filepath", filepath,
                    "page", page,
                    "errors", br.getErrors().size()
            );
        }

        @GetMapping("/mapstruct")
        public Map<String, Object> mapstructDemo() {
            var entity = MapStructTestFixtures.PersonEntity.builder()
                    .firstName("  alice ")
                    .lastName("Smith")
                    .age(30)
                    .build();
            var dto = this.personMapper.toDto(entity);
            var simpleDto = this.simpleMapper.toSimpleDto(entity);
            return Map.of(
                    "jakartaFullName", dto.getFullName(),
                    "jakartaAge", dto.getAge(),
                    "defaultFullName", simpleDto.getFullName()
            );
        }

        @GetMapping("/async")
        public String asyncDemo() throws Exception {
            return this.asyncWorkService.computeAsync("hello").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @Timeout(20)
    void restErgonomicsMapStructLombokAsyncAndSchedulingWorkEndToEnd() throws Exception {
        SCHEDULED_TICKS.set(0);
        Map<String, Object> config = new HashMap<>();
        config.put("EMBEDDED_SCAN_PACKAGE", "com.cyecize.summer.integrations");

        try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, config, SummerRestAndIntegrationsTest.class);
             HttpClient client = HttpClient.newBuilder()
                     .version(HttpClient.Version.HTTP_1_1)
                     .connectTimeout(Duration.ofSeconds(5))
                     .build()) {
            String base = "http://127.0.0.1:" + server.getPort();

            // 1. @RestController literal string (does NOT treat 'redirect:' as redirect)
            HttpResponse<String> lit = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/literal-string")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, lit.statusCode());
            assertEquals("redirect:/not-a-redirect", lit.body());

            // 2. HEAD falls back to GET route automatically with empty body
            HttpResponse<String> head = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/literal-string"))
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, head.statusCode());
            assertEquals("", head.body());

            // 3. Inherited controller method + ResponseEntity custom header
            HttpResponse<String> inh = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/inherited-ping")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, inh.statusCode());
            assertEquals("yes", inh.headers().firstValue("X-Inherited").orElse(null));
            assertEquals("pong", inh.body());

            // 4. @RequestBody + @Valid + JavaTimeModule + @RequestHeader + @CookieValue + ResponseEntity 201
            HttpResponse<String> created = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/items"))
                            .header("Content-Type", "application/json")
                            .header("x-client-id", "mobile-app")
                            .header("Cookie", "theme=light")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Widget\",\"createdOn\":\"2026-12-19\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(201, created.statusCode());
            assertEquals("/rest/items/1", created.headers().firstValue("Location").orElse(null));
            assertTrue(created.body().contains("\"name\":\"Widget\""));
            assertTrue(created.body().contains("\"createdOn\":\"2026-12-19\""));
            assertTrue(created.body().contains("\"clientId\":\"mobile-app\""));
            assertTrue(created.body().contains("\"theme\":\"light\""));

            // Validation failure returns 400
            HttpResponse<String> bad = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/items"))
                            .header("Content-Type", "application/json")
                            .header("X-Client-Id", "mobile-app")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(400, bad.statusCode());
            assertTrue(bad.body().contains("name-required"));

            // 5. Generic @RequestBody List<CreateItemDto>
            HttpResponse<String> batch = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/batch"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("[{\"name\":\"A\"},{\"name\":\"B\"}]"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, batch.statusCode());
            assertEquals("[\"A\",\"B\"]", batch.body());

            // 6. Underscore path variable {user_id} + wildcard {*filepath} + @RequestParam defaultValue + @Min validation
            HttpResponse<String> wild = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/users/42/files/docs/2026/report.pdf")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, wild.statusCode());
            assertTrue(wild.body().contains("\"userId\":42"));
            assertTrue(wild.body().contains("\"filepath\":\"docs/2026/report.pdf\""));
            assertTrue(wild.body().contains("\"page\":1"));
            assertTrue(wild.body().contains("\"errors\":0"));

            HttpResponse<String> invalidPage = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/users/42/files/a.txt?page=0")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, invalidPage.statusCode());
            assertTrue(invalidPage.body().contains("\"errors\":1"));

            // 7. @EnableMapStruct + Lombok + Jakarta DI uses=NameFormattingHelper on Java 25!
            HttpResponse<String> ms = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/mapstruct")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, ms.statusCode());
            assertTrue(ms.body().contains("\"jakartaFullName\":\"ALICE Smith\""));
            assertTrue(ms.body().contains("\"jakartaAge\":30"));
            assertTrue(ms.body().contains("\"defaultFullName\":\"  alice \""));

            // 8. @EnableAsync executes on a Java 25 Virtual Thread!
            HttpResponse<String> asyncResp = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/rest/async")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, asyncResp.statusCode());
            assertEquals("hello:vt=true", asyncResp.body());

            // 9. @EnableScheduling runs periodic ticks
            Thread.sleep(200);
            int ticksBeforeStop = SCHEDULED_TICKS.get();
            assertTrue(ticksBeforeStop >= 2, "Expected >= 2 scheduled ticks, got " + ticksBeforeStop);
        }

        // After server stops, scheduled tasks must be cancelled
        int afterStop = SCHEDULED_TICKS.get();
        Thread.sleep(150);
        assertTrue(SCHEDULED_TICKS.get() <= afterStop + 1, "Scheduled task must stop after server shutdown");
    }

    @Test
    void modelExposesAttributesMapForPluggableTemplateEngines() throws ViewNotFoundException {
        Model model = new Model();
        model.addAttribute("title", "Hello 1.4");
        model.addAttribute("count", 42);

        TemplateRenderingService customEngine = (view, m) ->
                view + ":" + m.getAttributes().get("title") + ":" + m.getAttributes().get("count");

        assertEquals("home.html:Hello 1.4:42", customEngine.render("home.html", model));
    }
}
