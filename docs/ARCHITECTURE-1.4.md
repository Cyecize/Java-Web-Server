# Javache 1.4 & Magic-IoC 3.0 — Architecture & Data Flow

## 1. Modular Dependency Architecture

Javache 1.4 replaces legacy fat JARs with a clean 11-module Maven reactor published individually to `https://mvn.cyecize.fun/releases`.

```mermaid
flowchart LR
    IOC["com.cyecize:ioc:3.0\n(Magic-IoC + ByteBuddy)"]
    HTTP["http:1.4\n(HttpRequest, HttpResponse,\nHttpResponseWriter)"]
    SOLET["solet:1.4\n(HttpSolet, SoletOutputStream)"]
    JAPI["javache-api:1.4\n(RequestHandler, ResourceAccessGuard,\nJavacheConfigValue)"]
    CORE["javache:1.4\n(ServerImpl Virtual Threads,\nConnectionHandlerImpl)"]
    TOYOTE["toyote:1.4\n(HTTP/1.1 Parser, Static/SPA,\nETag/Range/Gzip)"]
    BROC["broccolina:1.4\n(SoletDispatcher, Webapp Loader,\nSessionManagement)"]
    WS["javache-websocket:1.4\n(RFC 6455 Engine,\nWebSocketConfigurer)"]
    EMB["javache-embedded:1.4\n(JavacheEmbedded, EmbeddedServer)"]
    SUMMER["summer:1.4\n(MVC, REST, Security 1.4,\nJTwig, FileResponse, @Enable*)"]
    DIST["javache-dist:1.4\n(Standalone Server ZIP)"]

    SOLET --> HTTP
    JAPI --> IOC
    CORE --> JAPI
    CORE --> HTTP
    TOYOTE --> JAPI
    TOYOTE --> HTTP
    BROC --> JAPI
    BROC --> SOLET
    WS --> JAPI
    WS --> SOLET
    EMB --> CORE
    EMB --> TOYOTE
    EMB --> BROC
    EMB --> WS
    SUMMER --> SOLET
    SUMMER --> JAPI
    SUMMER --> WS
    DIST --> CORE
    DIST --> TOYOTE
    DIST --> BROC
    DIST --> WS
```

---

## 2. Standalone ClassLoader Hierarchy

In standalone mode (`javache-standard-1.4.zip`), JARs are partitioned across three classloader tiers so WebSocket APIs, HTTP types, and `ResourceAccessGuardRegistry` are shared seamlessly between handlers and isolated webapps without class duplication:

```mermaid
flowchart TD
    SYS["System ClassLoader (bin/*)\njavache-1.4, javache-api-1.4, ioc-3.0, byte-buddy, objenesis"]
    API["ApiClassLoader (api/*)\nhttp-1.4, solet-1.4, javache-websocket-1.4"]
    RH["RequestHandlersClassLoader (lib/*)\ntoyote-1.4, broccolina-1.4, tika-core, nio-multipart"]
    APP1["Webapp A URLClassLoader\nwebapps/ROOT/classes + webapps/ROOT/lib/* + lib/*"]
    APP2["Webapp B URLClassLoader\nwebapps/blog/classes + webapps/blog/lib/* + lib/*"]

    SYS --> API
    API --> RH
    API --> APP1
    API --> APP2
```

---

## 3. Connection, Virtual Threads & Request Pipeline

Every accepted TCP connection runs on its own **Java 25 Virtual Thread**, bounded by a `Semaphore` (`MAX_CONCURRENT_CONNECTIONS`, default `512`). A single connection can serve multiple Keep-Alive HTTP/1.1 requests or seamlessly upgrade in-place to RFC 6455 WebSocket frames:

```mermaid
sequenceDiagram
    participant Client
    participant Server as ServerImpl (Virtual Thread + Semaphore)
    participant Conn as ConnectionHandlerImpl (Keep-Alive Loop)
    participant Parser as ToyoteRequestHandler (order = MIN_VALUE)
    participant WS as WebSocketRequestHandler (order = 0)
    participant Static as ToyoteResourceHandler (order = 1)
    participant Broc as Broccolina SoletDispatcher (order = 2)

    Client->>Server: TCP Connect
    Server->>Conn: Spawn Virtual Thread (acquire permit)
    loop HTTP/1.1 Keep-Alive (up to max requests / timeout)
        Conn->>Parser: Parse Request Line, Headers, Chunked/Fixed Body
        alt Malformed / Smuggling / Timeout / Too Large
            Parser-->>Client: 400 / 408 / 413 / 414 / 431 + Close
        else WebSocket Upgrade (GET + Upgrade: websocket)
            Conn->>WS: Validate Key, Origin (CSWSH), HandshakeInterceptors
            WS-->>Client: HTTP/1.1 101 Switching Protocols
            WS->>Client: RFC 6455 Frame Loop (Text/Binary/Ping/Pong/Close)
        else Standard HTTP Request
            Conn->>Static: Locate Static Resource or SPA index.html
            Note over Static: Consults ResourceAccessGuardRegistry first!
            alt Static Found & Guard Allows
                Static-->>Client: 200 / 206 / 304 (ETag, Range, Gzip)
            else Guard Denied
                Static-->>Client: 401 / 403 / 303 Redirect
            else Not a Static Resource
                Conn->>Broc: Dispatch to matching HttpSolet (Summer)
                Broc-->>Client: Buffered or Chunked HTTP/1.1 Response
            end
        end
    end
    Conn-->>Server: Release Semaphore Permit & Close Socket
```

---

## 4. Concurrent Summer MVC & Security 1.4 Execution Flow

In 1.4, the `synchronized` lock on `DispatcherSolet.service()` was completely removed. Every concurrent Virtual Thread gets its own isolated `ThreadLocal<RequestContext>` and `ThreadLocal<UserDetails>`, while Magic-IoC 3.0 `ScopeProvider` proxies route `REQUEST`, `SESSION`, and platform beans (`HttpSoletRequest`, `HttpSoletResponse`, `Model`, `Principal`, `BindingResult`, `RedirectAttributes`) cleanly per thread:

```mermaid
flowchart TD
    REQ["Incoming HttpSoletRequest (Virtual Thread)"]
    CTX["Bind ThreadLocal RequestContext & Load UserDetails (unless STATELESS)"]
    SFC["SecurityFilterChain"]
    HDR["1. SecurityHeadersFilter\n(X-Content-Type-Options, X-Frame-Options, Referrer-Policy)"]
    CORS["2. CorsSecurityFilter\n(Origin check + OPTIONS 204 preflight)"]
    CSRF["3. CsrfSecurityFilter\n(Opt-in double-submit XSRF-TOKEN cookie)"]
    LOGOUT["4. LogoutSecurityFilter\n(Session invalidation + cookie expiry)"]
    AUTH["5. Auth Filters\n(HttpBasic / Custom addFilterBefore JWT/Bearer)"]
    AUTHZ["6. AuthorizationFilter\n(AntPathMatcher rules -> 401 EntryPoint / 403 Denied)"]
    INT["Summer Interceptors\n(including SecurityInterceptor @PreAuthorize)"]
    CTRL["Controller Invocation\n(@RequestBody, @PathVariable, @Valid, @AuthenticationPrincipal)"]
    AOP["Service Layer\n(Magic-IoC AOP: @PreAuthorize, @Async, @Transactional)"]
    RES["ActionMethodResultHandler\n(JSON, ResponseEntity, FileResponse, JTwig/Custom Template)"]
    FIN["finally: RequestContextHolder.clear() & Persist Lazy Session"]

    REQ --> CTX --> SFC
    SFC --> HDR --> CORS --> CSRF --> LOGOUT --> AUTH --> AUTHZ
    AUTHZ --> INT --> CTRL --> AOP --> RES --> FIN
```

### Static Resource Security (`ResourceAccessGuard`)

Toyote no longer requires swapping `TOYOTE_RESOURCE_HANDLER_ORDER` vs. `BROCCOLINA_SOLET_DISPATCHER_ORDER`. On startup, `DispatcherSolet` registers `SummerResourceAccessGuard` with `ResourceAccessGuardRegistry` (in `javache-api`). Whenever Toyote finds a static file or SPA fallback, it invokes all registered guards before opening or streaming the file — running the exact same `SecurityFilterChain` (or legacy `SecurityConfig`) rules and writing 401/403/redirect responses immediately if denied.

---

## 5. Magic-IoC 3.0 Container & `@Enable*` Lifecycle

```mermaid
flowchart LR
    SCAN["1. Classpath & JAR Scan\n+ @Import / @Enable* Traversal"]
    REG["2. ServiceRegistrar SPI\n(e.g. MapStructServiceRegistrar,\nAsync / Scheduling / WebSocket)"]
    MAP["3. Service & @Bean Mapping\n(@Primary, @Order, @Scope,\nScopeProvider, AliasFor)"]
    RES["4. Dependency Resolution\n(Cycle detection, @Qualifier,\n@Nullable, List/Set ordering)"]
    INST["5. Topological Instantiation\n(ByteBuddy + Objenesis proxies,\nsibling @Bean DFS order)"]
    PP["6. ServicePostProcessor\n& @PostConstruct"]
    CLOSE["7. Shutdown Hook\ncontainer.close() -> @PreDestroy"]

    SCAN --> REG --> MAP --> RES --> INST --> PP --> CLOSE
```

---

## 6. Architectural Readiness: HTTP/2 & Spring Parity Roadmap

### HTTP/2 Readiness (Prepared for Future 2.0)

Javache 1.4 deliberately isolated HTTP/1.1 wire serialization behind the `HttpResponseWriter` SPI (`Http1ResponseWriter`), upgraded `HttpRequest` to preserve `protocol`, raw target bytes, `long` `Content-Length`, and multi-value headers, and moved the concurrency model to Java 25 Virtual Threads (which map cleanly onto per-stream HTTP/2 workers).

Adding full native **HTTP/2 (RFC 9113)** in a future release requires four focused additions without changing application code (`Solet` or `Summer`):
1. **TLS + ALPN (`SSLServerSocket` / `SSLEngine`):** Negotiate `"h2"` vs `"http/1.1"` during the TLS handshake (`SSLParameters.setApplicationProtocols(new String[]{"h2", "http/1.1"})`).
2. **Binary Framing & Multiplexed Connection Loop:** Parse 9-byte HTTP/2 frame headers (`HEADERS`, `DATA`, `SETTINGS`, `WINDOW_UPDATE`, `PING`, `RST_STREAM`, `GOAWAY`) on one connection reader thread and dispatch each stream ID onto a Virtual Thread.
3. **HPACK Header Compression (RFC 7541):** Static/dynamic header table + Huffman codec for encoding/decoding `:method`, `:path`, `:scheme`, `:authority`, `:status`, and lowercase headers.
4. **`Http2ResponseWriter implements HttpResponseWriter`:** Frame headers & `SoletOutputStream` writes into `HEADERS` + flow-controlled `DATA` frames with stream-level and connection-level window updates.

*(Note: Behind Cloudflare Tunnel, clients already talk **HTTP/2 and HTTP/3 (QUIC)** to Cloudflare's edge while Cloudflare proxies over fast local HTTP/1.1 Keep-Alive to Javache — so most production deployments already get HTTP/2+3 externally today.)*

### Spring Boot Parity Matrix (1.4 Implemented vs. Future Candidates)

| Capability | Status in 1.4 | Notes |
|---|---|---|
| `@RestController`, `ResponseEntity`, `@RequestBody`, `@RequestHeader`, `@CookieValue` | **Implemented** | With Jackson `JavaTimeModule` & parameter validation |
| `SecurityFilterChain`, `HttpSecurity`, BCrypt, CORS, CSRF, `@PreAuthorize` AOP, `@AuthenticationPrincipal` | **Implemented** | Plus Toyote `ResourceAccessGuard` & legacy `SecurityConfig` compat |
| Native RFC 6455 WebSockets (`@EnableWebSocket`, `WebSocketConfigurer`, `HandshakeInterceptor`) | **Implemented** | Pure Java 25 on main HTTP port |
| `@EnableMapStruct` (+ Lombok), `@EnableAsync`, `@EnableScheduling`, `@Import` / `MagicPlugin` | **Implemented** | Extensible SPIs in Magic-IoC 3.0 |
| Native SPA fallback, `ETag`/`304`, `Range`/`206`, `gzip`, `FileResponse` | **Implemented** | Replaces custom SPA/download hacks |
| Spring-style `@ConfigurationProperties` typed binding & multi-profile `application-{profile}.properties` | *Future 1.5* | Currently `@Configuration("key")` + env vars |
| Declarative `@Cacheable` / `@EnableCaching` & `@Transactional` starter module | *Future 1.5* | Easily built as `@Import` plugins using Magic-IoC 3.0 `ServiceMethodAspectHandler` |
| OpenAPI 3 / Swagger generator & Actuator (`/health`, `/metrics`) | *Future 1.5* | Can be added as optional `@EnableActuator` / `@EnableOpenApi` modules |
| Built-in JPA/Data repository proxy (`CrudRepository` auto-implementation) | *Future 2.0* | Currently apps write clean `EntityManager` + `TransactionContext` repositories |
