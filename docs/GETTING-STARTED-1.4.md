# Getting Started with Javache & Summer 1.4 (Java 25 LTS)

This guide covers building modern web apps, REST APIs, SPAs, and real-time WebSocket services on **Javache 1.4**, **Summer MVC 1.4**, and **Magic-IoC 3.0**.

---

## 1. Prerequisites & Build Setup

- **JDK 25 LTS** (e.g., Eclipse Temurin 25)
- **Maven 3.9+** or **Gradle 8.10+**

### Maven (`pom.xml`)

```xml
<properties>
    <maven.compiler.release>25</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <version.javache>1.4</version.javache>
</properties>

<repositories>
    <repository>
        <id>cyecize-releases</id>
        <name>Cyecize Releases</name>
        <url>https://mvn.cyecize.fun/releases</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>com.cyecize</groupId>
        <artifactId>javache-embedded</artifactId>
        <version>${version.javache}</version>
    </dependency>
    <dependency>
        <groupId>com.cyecize</groupId>
        <artifactId>summer</artifactId>
        <version>${version.javache}</version>
    </dependency>
</dependencies>

<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-compiler-plugin</artifactId>
            <version>3.14.0</version>
            <configuration>
                <release>25</release>
                <parameters>true</parameters>
            </configuration>
        </plugin>
    </plugins>
</build>
```

### Gradle (`build.gradle`)

```groovy
repositories {
    mavenCentral()
    maven { url 'https://mvn.cyecize.fun/releases' }
}

dependencies {
    implementation 'com.cyecize:javache-embedded:1.4'
    implementation 'com.cyecize:summer:1.4'
}
```

> **Tip:** Always enable `-parameters` (`<parameters>true</parameters>`) so Summer can resolve parameter names cleanly when annotations omit explicit names.

---

## 2. Running Embedded vs. Standalone

### Embedded Mode (Recommended for Microservices & Docker)

Extend `DispatcherSolet` and start Javache from `main`:

```java
public class App extends DispatcherSolet {
    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("SERVER_PORT", "8000"));
        JavacheEmbedded.startServer(port, App.class);
    }
}
```

For integration tests, `JavacheEmbedded.startServerAsync(0, config, App.class)` starts on an ephemeral OS port (`server.getPort()`) and implements `AutoCloseable` for deterministic shutdown:

```java
try (EmbeddedServer server = JavacheEmbedded.startServerAsync(0, Map.of(), App.class)) {
    int port = server.getPort();
    // run HTTP / WebSocket assertions against http://127.0.0.1:<port>
}
```

### Standalone Mode (`javache-standard-1.4.zip`)

1. Download `javache-dist-1.4.zip` from `https://mvn.cyecize.fun/releases/com/cyecize/javache-dist/1.4/` (or build via `./mvnw clean package` -> `src/javache-dist/target/javache-standard-1.4.zip`).
2. Extract it. The layout cleanly separates classloader layers:
   - `bin/` — `javache-1.4.jar`, `javache-api-1.4.jar`, `ioc-3.0.jar`, `byte-buddy`, `objenesis`
   - `api/` — `http-1.4.jar`, `solet-1.4.jar`, `javache-websocket-1.4.jar` (shared parent of handlers & webapps)
   - `lib/` — `toyote-1.4.jar`, `broccolina-1.4.jar`, and their runtime dependencies
   - `config/` — `config.ini` & `request-handlers.ini`
   - `webapps/` — Drop your `ROOT.jar` (or `<appName>.jar` mounted at `/<appName>`) containing `classes/` and `lib/`
3. Start with `./StartJavache.sh` (Linux/macOS) or `StartJavache.bat` (Windows). Override port via `SERVER_PORT=8080 ./StartJavache.sh`.

---

## 3. REST Controllers, Routing & Validation

Summer 1.4 provides ergonomic Spring-like REST primitives:

- `@RestController` — serializes return values to JSON (`application/json`) automatically (with `JavaTimeModule` enabled for `LocalDate`, `LocalDateTime`, `Instant`, etc.).
- `ResponseEntity<T>` — fluent status, headers, and typed body builder (`ResponseEntity.ok(body)`, `ResponseEntity.created(uri).body(dto)`, `ResponseEntity.noContent().build()`).
- `@RequestBody` — binds JSON request payloads directly to records or POJOs (and works with `@Valid`).
- `@RequestHeader`, `@CookieValue`, `@RequestParam`, `@PathVariable`.
- Underscore & catch-all path variables: `/api/users/{user_id}` and `/files/{*filepath}`.
- Parameter-level validation: all built-in constraint annotations (`@NotNull`, `@NotEmpty`, `@Min`, `@Max`, `@MinLength`, `@MaxLength`, `@RegEx`, etc.) target both `FIELD` and `PARAMETER`.
- Automatic `HEAD` fallback for `@GetMapping` routes.

```java
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @PostMapping
    public ResponseEntity<OrderDto> create(
            @Valid @RequestBody CreateOrderRequest req,
            @RequestHeader("X-Correlation-Id") String correlationId,
            @AuthenticationPrincipal AppUser user) {
        OrderDto created = ...;
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-Correlation-Id", correlationId)
                .body(created);
    }

    @GetMapping("/download/{*path}")
    public FileResponse download(@PathVariable("path") String path) {
        return FileResponse.download(Path.of("/srv/files", path), "report.pdf");
    }
}
```

---

## 4. Security 1.4 (`SecurityFilterChain` + `HttpSecurity`)

Define a `SecurityFilterChain` `@Bean` with injected `HttpSecurity`:

### Stateless REST / JWT API

```java
@BeanConfig
public class ApiSecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthFilter jwtFilter) {
        return http
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                .cors(cors -> cors
                        .allowedOrigins("https://app.example.com")
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                        .allowedHeaders("Authorization", "Content-Type")
                        .allowCredentials(true))
                .addFilterBefore(jwtFilter, AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/admin/**", "/protected-static/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res) -> {
                            res.setStatusCode(HttpStatus.UNAUTHORIZED);
                            res.addHeader("Content-Type", "application/json");
                            res.setContent("{\"error\":\"Unauthorized\"}");
                        })
                        .accessDeniedHandler((req, res) -> {
                            res.setStatusCode(HttpStatus.FORBIDDEN);
                            res.addHeader("Content-Type", "application/json");
                            res.setContent("{\"error\":\"Forbidden\"}");
                        }))
                .build();
    }
}
```

### Stateful Browser App (BCrypt + CSRF + Session Rotation + Logout)

```java
@BeanConfig
public class WebSecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   UserDetailsService users,
                                                   PasswordEncoder encoder) {
        return http
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .httpBasic(users, encoder)
                .formLoginRedirect("/login")
                .csrf(csrf -> csrf.enable().ignoringRequestMatchers("/api/webhooks/**"))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .method(HttpMethod.POST)
                        .logoutSuccessUrl("/"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/login", "/register", "/static/**").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .build();
    }
}
```

- **Session Fixation Protection:** Call `principal.login(user, request)` on login to rotate `JAVACHE_SESSION_ID`, and `principal.logout(request)` on logout to invalidate and expire the cookie.
- **Static File Protection:** `SummerResourceAccessGuard` automatically enforces `SecurityFilterChain` (and legacy `SecurityConfig`) rules on Toyote static files and SPA fallbacks **regardless of request handler ordering**.
- **Service-Layer Method Security:** `@PreAuthorize(roles = {"ADMIN", "MODERATOR"})` works on both controllers and `@Service`/`@Component` beans via Magic-IoC AOP (`PreAuthorizeAspectHandler`).

---

## 5. Native RFC 6455 WebSockets (`@EnableWebSocket`)

WebSockets run natively on the **main HTTP server port** (zero external ports or libraries, automatic same-origin CSWSH protection, full access to `Principal` and `HttpOnly` session cookies during the handshake):

```java
@EnableWebSocket
public class GameApp extends DispatcherSolet {
    public static void main(String[] args) {
        JavacheEmbedded.startServer(8000, GameApp.class);
    }
}

@Component
public class GameWebSocketConfig implements WebSocketConfigurer {
    private final Principal principal;

    @Autowired
    public GameWebSocketConfig(Principal principal) {
        this.principal = principal;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new TextWebSocketHandler() {
                    @Override
                    protected void handleTextMessage(WebSocketSession session, TextMessage msg) throws Exception {
                        String user = (String) session.getAttributes().get("username");
                        session.sendMessage(new TextMessage(user + ": " + msg.getPayload()));
                    }
                }, "/ws/game")
                .addInterceptors(new HandshakeInterceptor() {
                    @Override
                    public boolean beforeHandshake(HttpSoletRequest req, HttpSoletResponse res,
                                                   WebSocketHandler handler, Map<String, Object> attrs) {
                        if (!principal.isUserPresent()) {
                            res.setStatusCode(HttpStatus.UNAUTHORIZED);
                            return false;
                        }
                        attrs.put("username", principal.getUser().getUsername());
                        return true;
                    }
                });
    }
}
```

---

## 6. Native SPA Hosting & `FileResponse`

Serve Angular / React / Vue SPAs with zero custom fallback hacks:

```java
JavacheEmbedded.startServer(8000, Map.of(
        JavacheConfigValue.SPA_ENABLED.name(), true,
        JavacheConfigValue.SPA_INDEX_FILE.name(), "/index.html",
        JavacheConfigValue.SPA_EXCLUDE_PREFIXES.name(), "/api,/ws",
        JavacheConfigValue.STATIC_RESOURCE_DIRS.name(), "/app/dist",
        JavacheConfigValue.ENABLE_GZIP_COMPRESSION.name(), true
), App.class);
```

- Client-side routes (`/dashboard/orders/42`) return `200` with `index.html`.
- Missing static files (`/missing.js`) and API prefixes (`/api/unknown`) return real `404`.
- Automatic `ETag` / `Last-Modified` / `304 Not Modified`, `Range` / `206 Partial Content`, and `gzip`.
- For controlled downloads, return `FileResponse.download(path, "отчет 2026.pdf")` or `FileResponse.stream(inputStream, "export.csv", "text/csv")` (supports RFC 5987 UTF-8 filenames, `Range`/`206`, and chunked streaming).

---

## 7. Built-in `@Enable*` Integrations & Custom Plugins

Annotate your `DispatcherSolet` subclass with any combination of:

- **`@EnableWebSocket`** — Activates native RFC 6455 WebSockets (`WebSocketConfigurer` beans).
- **`@EnableMapStruct`** — Auto-discovers MapStruct `*Impl` mappers (works cleanly with **Lombok 1.18.48 + MapStruct 1.6.3 + `lombok-mapstruct-binding:0.2.0` + `jakarta.inject-api:2.0.1`** using `@Mapper(componentModel = "jsr330", injectionStrategy = InjectionStrategy.CONSTRUCTOR)`).
- **`@EnableAsync`** — Runs `@Async` methods asynchronously on Java 25 Virtual Threads (supports `void` and `CompletableFuture<T>`).
- **`@EnableScheduling`** — Runs `@Scheduled(fixedRateMs = ..., fixedDelayMs = ..., initialDelayMs = ...)` methods on a managed scheduler automatically shut down via `@PreDestroy`.

### Building Your Own `@Enable*` Integration

Use Magic-IoC 3.0's `@Import` meta-annotation + `ServiceRegistrar` / `ServicePostProcessor` / `MagicPlugin`:

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import(MyFeatureRegistrar.class)
public @interface EnableMyFeature {}
```

Or customize Magic-IoC directly inside `DispatcherSolet.configureIoC(MagicConfiguration configuration)`.

---

## 8. Templates (JTwig on Java 25 & Pluggable Engines)

JTwig 5.87 works out-of-the-box on Java 25 LTS in Summer 1.4 (`parboiled-java:1.4.1`, `asm:9.11.1`, and `Java25SafeJtwigReflection` safely handling `jdk.proxy*` dynamic proxies and JDK classes without `InaccessibleObjectException`).

- Enable/disable template caching via `summer.templates.cache=true|false` in `application.properties` (defaults to `true`).
- To swap to another template engine (e.g., JTE, Pebble, Thymeleaf), simply register a `@Service` implementing `TemplateRenderingService` — Summer automatically prefers your bean over `TemplateRenderingTwigService`.
