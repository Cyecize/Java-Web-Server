# Chapter 1 — The HTTP/1.1 Request Pipeline (Javache Core & Toyote)

This chapter follows a single TCP connection from the moment a client connects until the HTTP response bytes are flushed back across the network.

---

## 1. Bootstrapping the Server (`StartUp` vs. `JavacheEmbedded`)

Javache can boot in two modes that converge on the **exact same runtime engine (`ServerImpl`)**:

- **Standalone mode** (`src/javache-web-server/server`):
  1. `StartJavache.sh` / `StartJavache.bat` runs `com.cyecize.StartUp` with `bin/*` on the classpath.
  2. `StartUp.main()` boots Magic-IoC over the `javache` core (`@JavacheComponent`) and stores the container in `IoC.setJavacheDependencyContainer(...)`.
  3. `ServerInitializerImpl.initializeServer()` runs:
     - `LibraryLoadingServiceImpl` scans `api/*.jar` and `lib/*.jar`.
     - `RequestHandlerLoadingServiceImpl` creates two `JavacheURLClassLoader`s: `ApiClassLoader` (`api/*`) as parent of `RequestHandlersClassLoader` (`lib/*`). It scans the JARs listed in `config/request-handlers.ini` (`toyote-1.4, javache-websocket-1.4, broccolina-1.4`) with Magic-IoC, finds all `RequestHandler` and `RequestDestroyHandler` beans, sorts the handlers by `order()`, and invokes `RequestHandler.init()` on each.
     - Registers a JVM shutdown hook (`server.stop()` + closing both Magic-IoC containers so `@PreDestroy` fires), then constructs and runs `ServerImpl`.
- **Embedded mode** (`src/javache-web-server/server-embedded`):
  1. Your app's `main()` calls `JavacheEmbedded.startServer(port, App.class)` (or `startServerAsync(...)` for tests).
  2. `JavacheEmbedded.bootstrap()` scans `StartUp`, `ToyoteRequestHandler`, `SoletDispatcher`, and `WebSocketRequestHandler` in a **single** Magic-IoC container using `@JavacheEmbeddedComponent` (avoiding collisions with standalone `@JavacheComponent` services).
  3. `EmbeddedRequestHandlerLoadingService` collects all `RequestHandler`s, sorts them by `order()`, calls `init()`, and hands them to the exact same `ServerImpl`.

---

## 2. Accepting Connections on Virtual Threads (`ServerImpl`)

**File:** `src/javache-web-server/server/src/main/java/com/cyecize/javache/core/ServerImpl.java`

When `ServerImpl.run()` starts:
1. Opens a `ServerSocket(port)` (supports `port = 0` for ephemeral OS port allocation) with a 2-second `accept()` timeout so shutdown checks remain responsive, and counts down `boundLatch` so `startServerAsync()` knows the exact bound port immediately.
2. Creates a Java 25 Virtual Thread executor:
   ```java
   Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("javache-conn-", 0).factory())
   ```
3. Creates a `Semaphore(MAX_CONCURRENT_CONNECTIONS)` (default `512`) to bound active connections and prevent file-descriptor or memory exhaustion under traffic spikes.
4. For every accepted `Socket`:
   - Acquires a permit from the semaphore, records the socket in `activeSockets` (so `stop()` can close idle sockets immediately instead of stalling shutdown), configures `setSoTimeout(60_000)`, constructs a fresh `ConnectionHandlerImpl`, and dispatches it on a new Virtual Thread.
   - A `finally` block always removes the socket from `activeSockets` and releases the semaphore permit.

Because Java 25 Virtual Threads park cheaply on blocking socket I/O without pinning OS carrier threads, Javache gets high concurrency with simple, readable synchronous `InputStream`/`OutputStream` code — no NIO selector state machines required.

---

## 3. The Connection & Keep-Alive Loop (`ConnectionHandlerImpl`)

**File:** `src/javache-web-server/server/src/main/java/com/cyecize/javache/core/ConnectionHandlerImpl.java`

One `ConnectionHandlerImpl` owns one TCP connection for its entire lifetime:

1. Wraps the raw socket streams **once** in a `BufferedInputStream(socket.getInputStream(), 8192)` and `BufferedOutputStream(socket.getOutputStream(), 8192)`.
   - **Why wrap once outside the loop?** In HTTP/1.1 Keep-Alive (and WebSocket upgrades), the client may pipeline or immediately send the next request or WebSocket frame right behind the previous one. Re-creating a `BufferedInputStream` per request would discard bytes already buffered from the TCP stream!
2. Loops up to `KEEP_ALIVE_MAX_REQUESTS` (default `100`):
   - Sets socket timeout to `HEADER_READ_TIMEOUT_MS` (default `10s`) on the first request (Slowloris defense) or `KEEP_ALIVE_TIMEOUT_MS` (default `15s`) when waiting for the next Keep-Alive request.
   - Peeks 1 byte via `mark(1)` / `read()` / `reset()` to detect clean EOF (`-1`) or idle timeout (`SocketTimeoutException`) between requests without logging spurious errors.
   - Allocates a **brand-new `RequestHandlerSharedData`** map for this single HTTP exchange and puts `CLIENT_CONNECTION` (the `Socket`) and `CONNECTION_KEEP_ALIVE` (`true`/`false`) into it.
   - Iterates through the pre-sorted `List<RequestHandler>`:
     ```java
     for (RequestHandler handler : this.requestHandlers) {
         if (handler.handleRequest(bufferedIn, bufferedOut, sharedData)) {
             break;
         }
     }
     ```
   - Calls `bufferedOut.flush()`.
   - Runs every `RequestDestroyHandler.destroy(sharedData)` inside a `finally` block (guaranteeing temp files are cleaned up even on error).
   - Checks two exit conditions before looping:
     - If `sharedData.getObject(CONNECTION_UPGRADED) == Boolean.TRUE` (e.g., WebSocket took over and already finished its frame loop), **break immediately**.
     - If `keepAliveEnabled` is `false`, or the request/response requested `Connection: close`, or `CONNECTION_KEEP_ALIVE` was flipped to `false`, **break**.
3. Closes the socket in the outer `finally` block.

---

## 4. Wire-Level HTTP/1.1 Parsing (`ToyoteRequestHandler` & `HttpRequestParserImpl`)

**Files:**
- `src/coyote-resource-handler/src/main/java/com/cyecize/toyote/handlers/ToyoteRequestHandler.java`
- `src/coyote-resource-handler/src/main/java/com/cyecize/toyote/services/HttpRequestParserImpl.java`
- `src/coyote-resource-handler/src/main/java/com/cyecize/toyote/services/ChunkedInputStream.java`

`ToyoteRequestHandler` always runs **first** (`order() == Integer.MIN_VALUE`). Think of it as the protocol translator that turns raw bytes into a clean `HttpRequest` object for every downstream handler (`WebSocketRequestHandler`, `ToyoteResourceHandler`, `Broccolina`):

### Step-by-Step Inside `HttpRequestParserImpl.parseHttpRequest(...)`

1. **Request Line (`METHOD TARGET HTTP/VERSION`):**
   - Reads bytes up to `\r\n` with a hard cap of `MAX_REQUEST_LINE_BYTES` (default `8192`). Exceeding this throws a `414 URI Too Long`.
   - Preserves the raw request target (`getRawRequestTarget()`), splits path vs. query string, and decodes the path using **RFC 3986 percent-decoding** (crucially preserving literal `+` characters in paths like `/files/c++.txt`, unlike `URLDecoder` which turns `+` into a space).
   - Decodes query parameters using `application/x-www-form-urlencoded` rules (where `+` *is* a space).
2. **Headers (RFC 9110 / 9112 & Anti-Smuggling):**
   - Reads headers until the blank `\r\n` line, enforcing `MAX_HEADER_BYTES` (`16 KB`) and `MAX_HEADER_COUNT` (`100`) — throwing `431 Request Header Fields Too Large` if exceeded.
   - Splits on the **first `:`** (not `: `, so values without spaces or containing colons like IPv6 `Host: [::1]:8000` work cleanly).
   - Stores headers in a **case-insensitive** map (`TreeMap<>(String.CASE_INSENSITIVE_ORDER)`) while also retaining multi-value lists (`getHeaderValues(name)`).
   - **Hard HTTP Request Smuggling rejections (`400 Bad Request`):**
     - Rejects whitespace before `:` (`Content-Length : 5`).
     - Rejects deprecated `obs-fold` line continuations.
     - Rejects requests containing **both** `Transfer-Encoding` and `Content-Length`.
     - Rejects duplicate `Content-Length` headers with conflicting values or negative/non-numeric values.
     - Rejects HTTP/1.1 requests missing a `Host` header.
   - Parses `Cookie` headers per RFC 6265 (splitting on the **first `=`** per cookie so Base64 values with `=` or `+` are never corrupted).
3. **Request Body (Content-Type & Transfer-Encoding Aware):**
   - **Chunked (`Transfer-Encoding: chunked`):** Wraps the input stream in `ChunkedInputStream`, which decodes hex chunk sizes, strips chunk extensions, validates `\r\n` boundaries, reads trailing headers until the terminating `0\r\n\r\n`, and enforces `MAX_REQUEST_SIZE` (`413 Payload Too Large`) on the decoded stream.
   - **Fixed-Length (`Content-Length: N`):** Reads at most `N` bytes (enforcing `MAX_REQUEST_SIZE` as `long`, supporting > 2 GB lengths safely where configured).
   - **Body Interpretation by `Content-Type`:**
     - `application/x-www-form-urlencoded` → parsed by `FormDataParserDefaultImpl` into `bodyParameters`.
     - `multipart/form-data` → streamed by `FormDataParserMultipartImpl` (`nio-multipart-parser`) into fields + `MultipartFile`s (temp files registered for cleanup by `ToyoteRequestDestroyHandler`).
     - `application/json`, XML, binary, or other types → preserved verbatim as raw `byte[]` (`getBodyBytes()`) and UTF-8 `String` (`getBody()`), never mangled as form fields!
4. **Error Handling:**
   - If parsing fails (`400`, `408`, `413`, `414`, `431`), `ToyoteRequestHandler` writes the error response directly, sets `CONNECTION_KEEP_ALIVE = false`, and returns `true` (stopping the chain).
   - Otherwise, it stores `HTTP_REQUEST` and a fresh `HTTP_RESPONSE` into `sharedData`, sets `CONNECTION_KEEP_ALIVE` based on `request.isKeepAlive()`, and returns **`false`** so the pipeline continues to `order = 0` (`WebSocketRequestHandler`), `order = 1` (`ToyoteResourceHandler`), and `order = 2` (`Broccolina`).

---

## 5. Static Files & Native SPA Serving (`ToyoteResourceHandler`)

**Files:**
- `src/coyote-resource-handler/src/main/java/com/cyecize/toyote/handlers/ToyoteResourceHandler.java`
- `src/coyote-resource-handler/src/main/java/com/cyecize/toyote/services/ResourceLocationServiceImpl.java`

Running at `order = 1` (by default):
1. Only handles `GET` and `HEAD` requests.
2. Uses `ResourceLocationServiceImpl.locateResource(requestURL)` to search:
   - The app's `classes/webapp/` directory
   - The app's `assets/` directory
   - Any external `STATIC_RESOURCE_DIRS` configured by the user
   - **Security (`C2` fix):** Every candidate path is resolved with `File.getCanonicalFile().toPath()` and verified with `candidate.startsWith(canonicalRoot)` — traversal attempts (`../`, `..\`, encoded `%2e%2e`, NUL bytes, or symlinks escaping the root) are rejected cleanly.
   - If a directory is requested and `ENABLE_DIRECTORY_INDEX=true`, automatically resolves `index.html` inside it.
3. **Native SPA Fallback:** If no static file exists AND `SPA_ENABLED=true`, AND the request is a `GET`/`HEAD` whose path does not start with any `SPA_EXCLUDE_PREFIXES` (`/api,/ws`) and does not look like a missing asset with a file extension (e.g., `/missing.js`), Toyote locates `SPA_INDEX_FILE` (`/index.html`) and serves it with `200 OK` (and `Cache-Control: no-cache` so browsers always fetch updated SPA manifests).
4. **Security Gate (`ResourceAccessGuard`):** *Before* reading a single byte of the file, Toyote calls every guard in `ResourceAccessGuardRegistry` (detailed in [Chapter 2](02-websockets-and-resource-guards.md)). If any guard denies access, Toyote immediately stops and returns `true`.
5. **Smart HTTP/1.1 Serving:**
   - Computes strong `ETag` (`"<size>-<mtime>"`) and `Last-Modified` -> returns **`304 Not Modified`** on matching `If-None-Match` or `If-Modified-Since`.
   - Applies configured `Cache-Control` rules (`CacheControlServiceImpl`).
   - Supports HTTP byte **`Range` (`206 Partial Content` / `416 Range Not Satisfiable`)** for resumable downloads and HTML5 video/audio seeking.
   - Compresses text/JS/CSS/JSON/SVG payloads > 1 KB with **`gzip`** when the client sends `Accept-Encoding: gzip` (`ENABLE_GZIP_COMPRESSION=true`) and sets `Vary: Accept-Encoding`.
   - Streams bytes in 8 KB chunks (never loading huge files into RAM) and honors `HEAD` by sending headers with an empty body.

---

## 6. Writing Responses Back to the Wire (`Http1ResponseWriter` & `SoletOutputStream`)

**Files:**
- `src/http-api/src/main/java/com/cyecize/http/Http1ResponseWriter.java`
- `src/solet-api/src/main/java/com/cyecize/solet/SoletOutputStream.java`

Javache 1.4 separates *what* a response contains (`HttpResponse`) from *how* it is serialized to HTTP/1.1 wire bytes (`HttpResponseWriter` -> `Http1ResponseWriter`):

- **Buffered responses** (`response.setContent(...)`): `Http1ResponseWriter.writeResponse(...)` validates headers against CRLF injection, automatically computes `Content-Length`, appends RFC 6265 `Set-Cookie` headers, sets `Connection: keep-alive` or `close`, and writes status line + headers + body (omitting body for `HEAD`, `204`, `304`, and `1xx`).
- **Streamed responses** (`SoletOutputStream extends OutputStream`): Used by `FileResponse` and streaming Solets.
  - Before the first chunk of headers is committed to the socket, `SoletOutputStream` executes all registered **`beforeHeadersCommit`** hooks (this is how Broccolina injects the `Set-Cookie: JAVACHE_SESSION_ID` header *even when a Solet streams directly to `OutputStream`*!).
  - If `Content-Length` is known (e.g., downloading a file on disk), it writes fixed-length bytes directly.
  - If `Content-Length` is unknown (e.g., streaming an `InputStream` via `FileResponse.stream(...)`), it automatically emits **`Transfer-Encoding: chunked`**, frames every `write(...)` in hex chunk headers, and terminates cleanly with `0\r\n\r\n` on `finish()`.
