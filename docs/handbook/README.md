# The Javache & Summer 1.4 Handbook (Учебник)

> **Purpose:** This handbook is a readable, end-to-end engineering textbook for **Javache Web Server 1.4** and **Summer MVC 1.4** on Java 25 LTS. It explains *why* each module exists, *which* classes own each responsibility, and *exactly* how a request travels from raw TCP bytes on a socket all the way through parsing, WebSockets, static files, security guards, filters, controllers, validation, templates, and back onto the wire.

---

## Table of Contents

1. **[Big Picture: The 11 Modules at a Glance](#1-big-picture-the-11-modules-at-a-glance)**
2. **[The Complete Journey of a Request (End-to-End Walkthrough)](#2-the-complete-journey-of-a-request-end-to-end-walkthrough)**
3. **[Deep-Dive Chapters](#3-deep-dive-chapters)**
   - [Chapter 1 — The HTTP/1.1 Request Pipeline (Javache Core & Toyote)](01-http-request-pipeline.md)
   - [Chapter 2 — How HTTP Becomes a WebSocket & How Summer Guards Static Files](02-websockets-and-resource-guards.md)
   - [Chapter 3 — Broccolina & How Summer MVC Takes Over (Plus `@Enable*` Integrations)](03-broccolina-to-summer-integration.md)
   - [Chapter 4 — Security 1.4: Inside the New `SecurityFilterChain`](04-security-filter-chain.md)
   - [Chapter 5 — Concurrency, Virtual Threads & Request Context Isolation](05-concurrency-and-virtual-threads.md)
   - [Chapter 6 — How 1.4 Deviates from 1.3 & Comparison to Apache Tomcat + Spring](06-1.3-to-1.4-evolution-and-tomcat-comparison.md)
4. **[Companion Textbook — Magic-IoC 3.0 Internals](../../../Magic-IoC-Container/docs/handbook/README.md)**

---

## 1. Big Picture: The 11 Modules at a Glance

Javache is deliberately designed as a **layered platform** where each mini-application has one clear job and communicates with neighboring layers only through small API contracts:

```mermaid
flowchart TB
    subgraph Foundation["1. Shared Contracts (Zero Server Logic)"]
        HTTP["http-api (http:1.4)\nHttpRequest, HttpResponse, HttpCookie,\nHttpSession, Http1ResponseWriter"]
        SOLET["solet-api (solet:1.4)\nHttpSolet, BaseHttpSolet, WebSolet,\nSoletConfig, SoletOutputStream"]
        JAPI["javache-api (javache-api:1.4)\nRequestHandler, RequestDestroyHandler,\nResourceAccessGuard, JavacheConfigValue, IoC"]
    end

    subgraph Engine["2. Server & Protocol Handlers"]
        CORE["javache (javache:1.4)\nStartUp, ServerImpl (Virtual Threads),\nConnectionHandlerImpl (Keep-Alive loop)"]
        TOYOTE["toyote (toyote:1.4)\nToyoteRequestHandler (order = MIN_VALUE)\nToyoteResourceHandler (order = 1)\nToyoteFallbackHandler (order = MAX_VALUE)"]
        WS["javache-websocket (1.4)\nWebSocketRequestHandler (order = 0)\nRFC 6455 Handshake & Frame Loop"]
        BROC["broccolina (broccolina:1.4)\nSoletDispatcher (order = 2)\nWebapp Loader & Session Manager"]
    end

    subgraph Framework["3. Application Framework & Packaging"]
        SUMMER["summer (summer:1.4)\nDispatcherSolet, Routing, Binding, Validation,\nSecurityFilterChain, JTwig, FileResponse, @Enable*"]
        EMB["javache-embedded (1.4)\nJavacheEmbedded, EmbeddedServer"]
        DIST["javache-dist (1.4)\nStandalone server zip (bin/, api/, lib/, config/, webapps/)"]
    end

    Engine --> Foundation
    SUMMER --> SOLET
    SUMMER --> JAPI
    SUMMER --> WS
    EMB --> Engine
    DIST --> Engine
```

### What Each Module Owns (In One Sentence Each)

| Module | Directory | Responsibility |
|---|---|---|
| **`http-api`** | `src/http-api` | Pure HTTP/1.1 data models (`HttpRequest`, `HttpResponse`, `HttpCookie`, `HttpSession`) and wire serializer (`Http1ResponseWriter`). Does **not** read sockets. |
| **`solet-api`** | `src/solet-api` | The application contract (`HttpSolet`, `BaseHttpSolet`, `@WebSolet`, `HttpSoletRequest`, `HttpSoletResponse`, `SoletOutputStream`). Apps code against this, never against Javache internals. |
| **`javache-api`** | `src/javache-web-server/api` | The plugin contract between the server core and request handlers (`RequestHandler`, `RequestDestroyHandler`, `ResourceAccessGuard`, `JavacheConfigValue`, `IoC` static bridge). |
| **`javache`** | `src/javache-web-server/server` | The TCP listener (`ServerImpl`), Java 25 Virtual Thread dispatcher, Keep-Alive connection loop (`ConnectionHandlerImpl`), config/logging services, and handler loader (`RequestHandlerLoadingServiceImpl`). Does **not** parse HTTP! |
| **`toyote`** | `src/coyote-resource-handler` | HTTP/1.1 wire parser (`ToyoteRequestHandler` + `HttpRequestParserImpl`), static file & SPA server (`ToyoteResourceHandler`), and 404 fallback (`ToyoteFallbackHandler`). |
| **`javache-websocket`** | `src/javache-websocket` | Native RFC 6455 WebSocket upgrade & frame engine (`WebSocketRequestHandler` at `order = 0`), CSWSH origin defense, and Spring-like `WebSocketConfigurer` API. |
| **`broccolina`** | `src/broccolina-request-handler` | Discovers and loads webapps (`ROOT.jar` or embedded classes), manages `HttpSession` cookies, and dispatches requests to the matching `HttpSolet` (`SoletDispatcher`). |
| **`javache-embedded`** | `src/javache-web-server/server-embedded` | Boots Javache + Toyote + WebSocket + Broccolina inside a single `main()` method without `bin/`/`lib/`/`webapps/` directories (`JavacheEmbedded`). |
| **`summer`** | `src/summer-mvc-framework` | Full MVC/REST framework packaged as a single `HttpSolet` subclass (`DispatcherSolet`). Powered by **Magic-IoC 3.0**. |
| **`javache-dist`** | `src/javache-dist` | Maven assembly that packages the standalone `javache-standard-1.4.zip` distribution. |

---

## 2. The Complete Journey of a Request (End-to-End Walkthrough)

The single most important concept in Javache is the **Ordered `RequestHandler` Chain**:

Javache Core (`ConnectionHandlerImpl`) knows **nothing** about HTTP syntax, WebSockets, files, or Summer controllers. Its entire job is to open a `BufferedInputStream` and `BufferedOutputStream` on a TCP socket, create a fresh `RequestHandlerSharedData` map for each HTTP request in the Keep-Alive loop, and call every registered `RequestHandler.handleRequest(in, out, sharedData)` **in ascending `order()` order** until one returns `true` (meaning *"I finished handling this request and wrote the response"*):

| Order | Handler Class | Module | What It Does | Returns `true`? |
|---|---|---|---|---|
| `Integer.MIN_VALUE` | `ToyoteRequestHandler` | `toyote` | Reads HTTP/1.1 request line, headers, and body from `BufferedInputStream`, populates `HTTP_REQUEST` & `HTTP_RESPONSE` in `sharedData`. | Only on parse/DoS error (`400`/`408`/`413`/`414`/`431`). Normally returns `false` so the next handler processes the parsed request! |
| `0` | `WebSocketRequestHandler` | `javache-websocket` | Checks if the request is `GET` + `Upgrade: websocket` matching a registered endpoint. If not, returns `false` in O(1). If yes, validates Origin + `HandshakeInterceptor`s, writes `101 Switching Protocols`, and owns the socket for the WebSocket frame loop. | `true` whenever a WebSocket endpoint matched (whether upgraded or rejected with `400`/`401`/`403`). |
| `1` *(default)* | `ToyoteResourceHandler` | `toyote` | Looks for a static file (in `webapp/`, `assets/`, or `STATIC_RESOURCE_DIRS`) or an SPA `index.html` fallback. **Before serving any file**, consults `ResourceAccessGuardRegistry` (which runs Summer's security rules!). Handles `ETag`/`304`, `Range`/`206`, `gzip`. | `true` if a static file/SPA page was served **or** blocked by a `ResourceAccessGuard`. Returns `false` if no file exists. |
| `2` *(default)* | `SoletDispatcher` | `broccolina` | Wraps `HttpRequest`/`HttpResponse` as `HttpSoletRequest`/`HttpSoletResponse`, attaches `HttpSession` + lazy `Set-Cookie` commit hook, finds the matching `HttpSolet` (typically Summer's `DispatcherSolet`), calls `solet.service(...)`, and flushes `SoletOutputStream`. | `true` if a Solet matched and intercepted the request (`hasIntercepted() == true`). |
| `Integer.MAX_VALUE` | `ToyoteFallbackHandler` | `toyote` | Catch-all when nothing above returned `true`: writes a clean `404 Not Found` HTTP response. | Always `true`. |

After the chain finishes (even if an exception occurs), `ConnectionHandlerImpl` always runs every `RequestDestroyHandler` (e.g., `ToyoteRequestDestroyHandler` deletes any temporary multipart upload files). If the connection was **not** upgraded to WebSocket and both client and server agree on `Keep-Alive`, `ConnectionHandlerImpl` loops to read the next HTTP/1.1 request on the **same TCP socket**!

```mermaid
flowchart TD
    SOCK["TCP Socket Accepted\nServerImpl.run() -> Virtual Thread"]
    CONN["ConnectionHandlerImpl.run()\nKeep-Alive Loop + BufferedInputStream"]
    H1["Order = MIN_VALUE\nToyoteRequestHandler\nParse HTTP/1.1 -> sharedData"]
    H2{"Order = 0\nWebSocketRequestHandler\nUpgrade: websocket?"}
    WSLOOP["HTTP 101 Switching Protocols\nRFC 6455 Frame Loop\n(Until Close)"]
    H3{"Order = 1\nToyoteResourceHandler\nStatic File or SPA?"}
    GUARD{"ResourceAccessGuardRegistry\nSummerResourceAccessGuard"}
    STATIC["Serve Static File\nETag/304, Range/206, Gzip"]
    H4{"Order = 2\nBroccolina SoletDispatcher\nMatch HttpSolet?"}
    SUMMER["Summer DispatcherSolet\nRequestContext -> SecurityFilterChain\n-> Interceptors -> Controller -> Result"]
    H5["Order = MAX_VALUE\nToyoteFallbackHandler\n404 Not Found"]
    CLEAN["finally: RequestDestroyHandlers\n(delete temp multipart files)"]

    SOCK --> CONN --> H1
    H1 -->|"Parse Error 4xx"| CLEAN
    H1 -->|"Parsed OK (false)"| H2
    H2 -->|"Matched WS (true)"| WSLOOP --> CLEAN
    H2 -->|"Normal HTTP (false)"| H3
    H3 -->|"File Found"| GUARD
    GUARD -->|"Allowed"| STATIC --> CLEAN
    GUARD -->|"Denied (401/403/303)"| CLEAN
    H3 -->|"Not Found (false)"| H4
    H4 -->|"Matched Solet (true)"| SUMMER --> CLEAN
    H4 -->|"Not Handled (false)"| H5 --> CLEAN
```

---

## 3. Deep-Dive Chapters

Read the chapters in order for a complete textbook progression, or jump straight to the subsystem you are working on:

- **[Chapter 1 — The HTTP/1.1 Request Pipeline](01-http-request-pipeline.md):** Socket accept, Virtual Threads, Keep-Alive, `ToyoteRequestHandler`, `HttpRequestParserImpl`, anti-smuggling, chunked transfer encoding, `Http1ResponseWriter`, and `SoletOutputStream`.
- **[Chapter 2 — WebSockets & Cross-Module Resource Guards](02-websockets-and-resource-guards.md):** Exactly where and how an HTTP request upgrades to WebSocket (`order = 0`), classloader sharing via `api/`, `WebSocketBootstrap`, and how Summer protects Toyote's static files via `ResourceAccessGuard` without order swapping.
- **[Chapter 3 — Broccolina & How Summer MVC Takes Over](03-broccolina-to-summer-integration.md):** Standalone vs. embedded app loading, classloaders, session cookies, the `SoletDispatcher` → `DispatcherSolet` handoff, Summer's internal routing/binding/validation/rendering pipeline, and `@Enable*` integrations.
- **[Chapter 4 — Security 1.4: Inside the New `SecurityFilterChain`](04-security-filter-chain.md):** Filter-by-filter walkthrough of `HttpSecurity` & `SecurityFilterChain`, stateless vs. stateful modes, CSRF, CORS, BCrypt, session rotation, AOP `@PreAuthorize`, and coexistence with legacy `SecurityConfig`.
- **[Chapter 5 — Concurrency, Virtual Threads & Request Context Isolation](05-concurrency-and-virtual-threads.md):** How `synchronized` was removed from `DispatcherSolet.service()`, how every request/session bean and constraint validator stays isolated across concurrent Virtual Threads, and how same-session concurrent updates stay race-free.
- **[Chapter 6 — 1.3 → 1.4 Architectural Evolution & Tomcat Comparison](06-1.3-to-1.4-evolution-and-tomcat-comparison.md):** Exact breakdown of what changed/moved between 1.3 and 1.4, plus a module-by-module comparison to the real Apache Tomcat + Spring Boot stack.
