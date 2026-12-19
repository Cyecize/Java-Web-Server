# Chapter 2 — How HTTP Becomes a WebSocket & How Summer Guards Static Files

Two of the biggest architectural additions in Javache 1.4 involve **cross-module coordination**:
1. Upgrading a normal HTTP/1.1 connection into a full-duplex **RFC 6455 WebSocket** on the exact same port.
2. Letting **Summer** enforce its security rules on **Toyote's** static files without coupling Toyote to Summer or swapping handler orders.

This chapter walks through the exact mechanics of both.

---

## Part A: Where and How an HTTP Request Becomes a WebSocket

In Javache 1.3, you could not open WebSockets inside Javache at all — apps like `tttjavache` had to embed an external `org.java-websocket` server on a second port (`8090`), expose a second domain (`wss://ws-ttt...`), and leak `JAVACHE_SESSION_ID` via JavaScript into `?sessionId=...`.

In Javache 1.4, **WebSockets are a first-class `RequestHandler`** in the `javache-websocket` module.

### 1. Why `javache-websocket` Lives in `api/` (ClassLoader Sharing)

In standalone Javache:
- `bin/` (`System ClassLoader`) holds `javache`, `javache-api`, and `ioc`.
- `api/` (`ApiClassLoader`) is the **shared parent** of BOTH `RequestHandlersClassLoader` (`lib/*`) AND every webapp's `URLClassLoader`.

Because `javache-websocket-1.4.jar` is placed in `api/` (and `RequestHandlerLoadingServiceImpl` scans both `lib/` and `api/` for handler names listed in `config/request-handlers.ini`), the server's `WebSocketRequestHandler` and every hosted webapp's `WebSocketConfigurer` see the **exact same `WebSocketEndpointRegistry` class and static registry**!

### 2. Registration Time (Startup): How Summer Publishes Endpoints

When a Summer app annotates its `DispatcherSolet` subclass with **`@EnableWebSocket`**:
1. `@EnableWebSocket` carries Magic-IoC's `@Import(WebSocketBootstrap.class)`.
2. During Magic-IoC scanning, `ServicesScanningServiceImpl` follows `@Import` and registers `WebSocketBootstrap` (`@Service`) as a managed bean.
3. At the end of `DispatcherSolet.init()`, Summer calls `webSocketBootstrap.initialize(dependencyContainer, soletConfig)`.
4. `WebSocketBootstrap` discovers every `@Component`/`@Service` implementing `WebSocketConfigurer`, creates a `WebSocketHandlerRegistry`, and invokes `configurer.registerWebSocketHandlers(registry)`.
5. **The crucial integration wrapper:** `WebSocketBootstrap` wraps every registered `HandshakeInterceptor` in a Summer bridge interceptor that:
   - Binds `RequestContextHolder.setContext(new RequestContext(request, response))` on the handshake thread.
   - Loads `UserDetails` from `request.getSession()` into `UserDetailsContextHolder` (so Summer's **`Principal`** works normally inside `beforeHandshake(...)`!).
   - Clears `RequestContextHolder` in a `finally` block.
6. Finally, `WebSocketBootstrap` registers each endpoint (path pattern, handler, wrapped interceptors, allowed origins, max message size, `contextPath`, and `soletConfig` containing `HttpSessionStorage`) into `WebSocketEndpointRegistry`.
7. On shutdown (`@PreDestroy`), `WebSocketBootstrap` unregisters the app's endpoints cleanly.

### 3. Request Time: The Exact Moment HTTP Turns Into WebSocket

Now trace what happens when a browser executes `new WebSocket("wss://example.com/ws")`:

```mermaid
sequenceDiagram
    participant Browser
    participant Conn as ConnectionHandlerImpl
    participant Toyote as ToyoteRequestHandler (order = MIN)
    participant WS as WebSocketRequestHandler (order = 0)
    participant Boot as Summer WebSocketBootstrap Wrapper
    participant App as App HandshakeInterceptor & Handler

    Browser->>Conn: GET /ws HTTP/1.1\nUpgrade: websocket\nConnection: Upgrade\nSec-WebSocket-Key: ...\nOrigin: https://example.com\nCookie: JAVACHE_SESSION_ID=...
    Conn->>Toyote: handleRequest(bufferedIn, bufferedOut, sharedData)
    Toyote-->>Conn: Parses HTTP/1.1 into sharedData -> returns false
    Conn->>WS: handleRequest(bufferedIn, bufferedOut, sharedData)
    WS->>WS: 1. isWebSocketUpgradeRequest(req)? YES
    WS->>WS: 2. WebSocketEndpointRegistry.match("/ws") -> Found!
    WS->>WS: 3. Validate Sec-WebSocket-Version == 13 & 16-byte Key
    WS->>WS: 4. CSWSH Origin check (Origin authority vs Host)
    WS->>WS: 5. Resolve HttpSession from HttpOnly JAVACHE_SESSION_ID cookie
    WS->>Boot: beforeHandshake(soletReq, soletRes, handler, attrs)
    Boot->>App: Bind RequestContext + Principal -> run app auth check
    App-->>WS: true (attrs.put("user", user))
    WS->>Conn: sharedData.put(CONNECTION_UPGRADED, true)\nsocket.setSoTimeout(0)
    WS-->>Browser: HTTP/1.1 101 Switching Protocols\nSec-WebSocket-Accept: SHA1(key + GUID)
    Note over Browser,WS: TCP socket is now an RFC 6455 binary frame stream!
    WS->>App: handler.afterConnectionEstablished(session)
    loop Synchronous Read Loop on this Virtual Thread
        Browser->>WS: Masked Client Frame (Text / Binary / Ping / Close)
        WS->>WS: Unmask, reassemble fragments, enforce maxMessageSize
        WS->>App: handler.handleMessage(session, message)
        App->>Browser: session.sendMessage(...) (synchronized on writeLock)
    end
    WS->>App: finally: handler.afterConnectionClosed(session, closeStatus)
    WS-->>Conn: returns true -> ConnectionHandlerImpl exits Keep-Alive loop & closes socket
```

Notice five clean engineering details in that flow:
1. **Zero overhead on normal HTTP requests:** If `Upgrade: websocket` is absent, `WebSocketRequestHandler.handleRequest()` returns `false` in ~3 nanoseconds and the request flows untouched to Toyote/Broccolina.
2. **Same-origin CSWSH protection by default:** If `allowedOrigins` is not overridden, `WebSocketHandshake.isOriginAllowed()` verifies that the browser's `Origin` host matches the request's `Host` header (handling default ports `:80`/`:443` behind Cloudflare/Nginx automatically). Cross-site hijack attempts receive `403 Forbidden` *before* any interceptor or handler runs.
3. **No cookie-in-URL hacks:** Because the upgrade happens on the same origin and port, the browser automatically includes the **`HttpOnly`** `JAVACHE_SESSION_ID` cookie. `WebSocketRequestHandler` resolves the live `HttpSession` from `soletConfig`'s `HttpSessionStorage` (supporting context-path-scoped cookie names too!).
4. **Why `ConnectionHandlerImpl` shares `BufferedInputStream`:** Once `101 Switching Protocols` is written, `WebSocketRequestHandler` reads RFC 6455 frames directly from the **same** `BufferedInputStream` — zero lost bytes if the client sends its first frame immediately after the upgrade handshake.
5. **Thread-safe broadcasting & shutdown:** Multiple server threads (e.g., Player 1's request thread, a timer, or Player 2's WebSocket thread) can call `session.sendMessage(...)` simultaneously because `WebSocketSessionImpl` serializes every frame write — and `close()` socket teardown — under a per-session `writeLock`.

---

## Part B: How Summer Guards Toyote's Static Files Across Module Boundaries

### The 1.3 Problem (Why Handler-Order Swapping Was Awful)

In Javache 1.3:
- `ToyoteResourceHandler` had `order = 1`, and `Broccolina` (`SoletDispatcher`) had `order = 2`.
- That meant Toyote served `/secret/payroll.pdf` **before** Broccolina or Summer ever knew the request existed!
- The 1.3 workaround was to tell users to swap `TOYOTE_RESOURCE_HANDLER_ORDER = 2` and `BROCCOLINA_SOLET_DISPATCHER_ORDER = 1` and enable `BROCCOLINA_TRACK_RESOURCES = true`, forcing *every* static asset (CSS, images, fonts) through Summer's controller routing just to let `SecurityInterceptor` reject protected folders.

### The 1.4 Solution: `ResourceAccessGuard` SPI in `javache-api`

Look at the dependency graph:
- **Toyote** depends on `javache-api` (it does **not** depend on Summer!).
- **Summer** also depends on `javache-api` (it does **not** depend on Toyote!).

So Javache 1.4 places a tiny 1-method SPI inside `javache-api`:

**Files:**
- `src/javache-web-server/api/src/main/java/com/cyecize/javache/api/ResourceAccessGuard.java`
- `src/javache-web-server/api/src/main/java/com/cyecize/javache/api/ResourceAccessGuardRegistry.java`
- `src/summer-mvc-framework/src/main/java/com/cyecize/summer/areas/security/SummerResourceAccessGuard.java`

```java
public interface ResourceAccessGuard {
    boolean canAccess(Object rawRequest,
                      Object rawResponse,
                      OutputStream outputStream,
                      RequestHandlerSharedData sharedData) throws IOException;
}
```

### How It Works End-to-End

```mermaid
flowchart LR
    subgraph Startup["Startup (DispatcherSolet.init)"]
        DS["Summer DispatcherSolet"]
        REG["ResourceAccessGuardRegistry\n(in javache-api / System CL)"]
        DS -->|"registers SummerResourceAccessGuard\n(holding SecurityFilterChain & SecurityConfig)"| REG
    end

    subgraph Runtime["Runtime (GET /protected-static/report.pdf)"]
        TRH["ToyoteResourceHandler (order = 1)\nLocates file on disk"]
        CHK["Calls ResourceAccessGuardRegistry.checkAccess(...)"]
        SRAG["SummerResourceAccessGuard.canAccess(...)"]
        ALLOW["Returns true -> Toyote streams file\n(with Security/CORS headers already attached!)"]
        DENY["Writes 401/403/303 response & returns false\n-> Toyote aborts immediately"]

        TRH --> CHK --> SRAG
        SRAG -->|"Authorized"| ALLOW
        SRAG -->|"Unauthorized / Forbidden"| DENY
    end
```

Step-by-step at runtime:
1. `ToyoteResourceHandler` (`order = 1`) locates the requested file (or SPA `index.html` fallback).
2. Before reading the file, Toyote iterates over `ResourceAccessGuardRegistry.getGuards()` and invokes `guard.canAccess(request, response, outputStream, sharedData)`.
3. Inside `SummerResourceAccessGuard.canAccess(...)`:
   - Checks whether `requestURL` belongs to this app's `contextPath`.
   - Wraps `request`/`response` as `HttpSoletRequest`/`HttpSoletResponse`.
   - If the app configured a **1.4 `SecurityFilterChain`**:
     - Binds `RequestContextHolder`, loads existing `HttpSession` + `UserDetails` (unless `STATELESS`), and runs `securityFilterChain.execute(soletRequest, soletResponse, null)`!
     - **Bonus:** Any custom authentication filter (e.g., JWT/Bearer), `SecurityHeadersFilter` (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`), and `CorsSecurityFilter` run on static files automatically!
     - If any filter denies access (writes 401/403/redirect), `SummerResourceAccessGuard` flushes the response and returns `false`.
   - If the app configured a **legacy 1.3 `SecurityConfig`**:
     - Evaluates all matching `SecuredArea` patterns with normalized paths, invokes `notLoggedInHandler` / `notPrivilegedHandler` if denied, writes the response, and returns `false`.
   - Always clears `RequestContextHolder` in `finally`.
4. If every guard returns `true`, Toyote proceeds to serve the static file (with `ETag`, `Range`, `gzip`, and any security/CORS headers already added to `response`).
5. On `DispatcherSolet.destroy()`, Summer unregisters its guard from `ResourceAccessGuardRegistry`.

**Result:** Static files stay fast at `order = 1`, Toyote remains 100% decoupled from Summer, and static assets are **always** protected regardless of `TOYOTE_RESOURCE_HANDLER_ORDER` vs `BROCCOLINA_SOLET_DISPATCHER_ORDER`.
