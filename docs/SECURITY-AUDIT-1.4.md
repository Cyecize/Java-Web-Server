# Javache & Summer 1.4 — Security Audit & Hardening Report

> **Scope:** All 11 modules of `Java-Web-Server` (`http`, `solet`, `javache-api`, `javache`, `toyote`, `broccolina`, `javache-websocket`, `javache-embedded`, `summer`, `javache-dist`), `Magic-IoC-Container` (`ioc:3.0`), and the self-hosted Reposilite Maven repository (`https://mvn.cyecize.fun`).

---

## 1. Summary of Vulnerabilities & Gaps Remediated in 1.4

| ID | Component | Category | Severity | Resolution in 1.4 |
|----|-----------|----------|----------|-------------------|
| **C2** | `toyote` | Path Traversal (`replaceFirst` + missing canonical boundary check) | **Critical** | Replaced string manipulation with strict `File.getCanonicalFile().toPath()` confinement (`candidate.startsWith(canonicalRoot)`), NUL-byte rejection, and exact prefix stripping. *(Note: live embedded Docker apps were shielded only because `MAIN_APP_JAR_NAME=""`, whereas standalone `ROOT` deployments were exposed.)* |
| **C3** | `broccolina` | Zip Slip (`JarFileUnzipServiceImpl`) | **Critical** | Canonical destination path check (`!destPath.startsWith(targetDir)`) throws `SecurityException` before creating any file or directory. |
| **C4** | `summer` + `toyote` | Unprotected Static Resources / Fragile Handler Order | **Critical** | Introduced `ResourceAccessGuard` SPI (`ResourceAccessGuardRegistry`) consulted by Toyote before serving static files or SPA fallbacks; `SummerResourceAccessGuard` enforces both `SecurityFilterChain` and legacy `SecurityConfig` regardless of handler order. |
| **C5** | `summer` | Auth Bypass (`SecurityInterceptor` returning `true` after non-throwing handler + `//` double-slash bypass) | **Critical** | Fail-closed (`return false`), evaluate *all* matching `SecuredArea`s, normalize duplicate slashes & case, and enforce `AntPathMatcher` normalization in `SecurityFilterChain`. |
| **C7 / H8** | `http` + `broccolina` | CRLF Header/Cookie Injection + Insecure Session Cookies | **High** | Strict CRLF/NUL validation in `HttpResponseImpl` and `HttpCookieImpl`; session cookies now set `HttpOnly; SameSite=Lax`, `Max-Age`/`Expires`, context-path scoping, lazy persistence, and automatic `Secure` when `X-Forwarded-Proto: https` is present. |
| **S1** | `toyote` (`HttpRequestParserImpl`) | HTTP/1.1 Request Smuggling & Slowloris DoS | **High** | Rejects `Transfer-Encoding` + `Content-Length` coexistence, duplicate differing `Content-Length`, `obs-fold`, whitespace before header `:`, oversized request lines (`414`), oversized/excessive headers (`431`), oversized bodies (`413`), and slow header reads (`408`). |
| **S2** | `javache` (`ServerImpl`) | Unbounded Thread / Connection Exhaustion | **High** | Virtual Threads bounded by configurable `MAX_CONCURRENT_CONNECTIONS` semaphore (default `512`), bounded Keep-Alive timeout (`15s`) and max requests (`100`). |
| **S3** | `summer` (`RequestProcessorImpl`) | Reflected XSS & Stack Trace Exposure on HTTP 500 | **Medium** | Escapes HTML entities in exception messages/traces and honors `JAVACHE_PRINT_EXCEPTIONS=false` to suppress details in production. |
| **S4** | `summer` (`SecurityFilterChain`) | Session Fixation, Missing CSRF/CORS/Headers, Wildcard+Credentials | **High** | Added `Principal.login(user, request)` session-ID rotation, `Principal.logout(request)` invalidation + cookie expiry, double-submit CSRF (`CsrfSecurityFilter` running before logout with constant-time `MessageDigest.isEqual`), `SecurityHeadersFilter` (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`), fail-fast validation rejecting CORS `allowedOrigins("*")` + `allowCredentials(true)`, and dummy BCrypt hash verification in `HttpBasicAuthenticationFilter` against username timing oracles. |
| **S5** | `javache-websocket` | Cross-Site WebSocket Hijacking (CSWSH) & Frame DoS | **High** | Strict RFC 6455 client-masking enforcement, `MAX_MESSAGE_SIZE` cap across both single and fragmented frames, control frame <= 125B validation, strict UTF-8 validation, and default same-origin `Origin` vs `Host` enforcement. |
| **S6** | `summer` (`TemplateRenderingTwigService` + `FileResponseWriter`) | Template Traversal & `Content-Disposition` Header Injection | **Medium** | Canonical path containment under `templates/`, `..`/NUL rejection, and RFC 5987 sanitized `Content-Disposition`. |
| **S7** | `maven-repo` (Reposilite) | Unauthorized Artifact Publishing & Credential Hygiene | **High** | Verified anonymous `PUT` returns `401 Unauthorized`; read-only public access on `/releases` and `/snapshots`; publish token stored host-only with `chmod 600`. |

---

## 2. Operational Production Checklist & Residual Considerations

1. **TLS Termination (Cloudflare Tunnel / Nginx / Caddy):**
   - Javache 1.4 speaks plain HTTP/1.1 (`http`/`ws`) and expects a reverse proxy to terminate TLS (`https`/`wss`) and forward `X-Forwarded-Proto: https` and `Host`.
   - **Trust Boundary:** Only expose Javache on `127.0.0.1` or an isolated Docker network behind the trusted proxy; otherwise an untrusted client could spoof `X-Forwarded-Proto`.
2. **Disable Stack Traces in Production:**
   - Set `JAVACHE_PRINT_EXCEPTIONS=false` (via env var or `config.ini`) in production deployments.
3. **Stateful vs Stateless Security:**
   - For REST APIs / SPAs using Bearer/JWT tokens, use `SessionCreationPolicy.STATELESS` so zero `JAVACHE_SESSION_ID` cookies are ever emitted.
   - For cookie-authenticated browser apps, always call `principal.login(user, request)` on authentication, `principal.logout(request)` on logout, and enable `.csrf(CsrfConfiguration::enable)` on mutating forms/APIs.
   - **In-Memory Session Storage:** `HttpSessionStorageImpl` stores sessions in JVM memory; add an external session store (e.g., Redis) if scaling horizontally across multiple replicas.
   - **Session Inactivity Eviction:** Currently sessions expire via cookie `Max-Age` (7 days) and explicit `logout()`. Consider adding a periodic idle-session TTL sweep in a future 1.5 release for high-traffic multi-week deployments.
4. **Rate Limiting & Brute-Force Protection:**
   - Apply rate limiting at Cloudflare WAF / reverse proxy level for `/login`, `/register`, and authentication endpoints.
5. **Dependency Maintenance:**
   - Core Javache (`http`, `solet`, `javache-api`, `javache`, `javache-websocket`, `ioc`) has minimal dependencies (`byte-buddy:1.17.5`, `objenesis:3.4`).
   - `toyote` depends on `tika-core:2.9.2` (MIME detection only, no full `tika-parsers` attack surface) and `nio-multipart-parser:1.1.0`.
   - `summer` depends on `jackson-databind:2.18.3`, `jbcrypt:0.4`, and `jtwig-core:5.87.0.RELEASE` (with `parboiled-java:1.4.1` and `asm:9.11.1`). Remember JTwig 5.x is upstream EOL — Summer 1.4's pluggable `TemplateRenderingService` SPI allows swapping to a modern engine (e.g., JTE, Pebble, Thymeleaf) whenever desired.
6. **Legacy `SecurityConfig` Deprecation:**
   - `SecurityConfig` remains supported for 1.3 compatibility, but new apps should use `SecurityFilterChain` + `HttpSecurity`. When using `SecurityConfig` with cookie-based forms, `GET /logout` is vulnerable to cross-site logout triggers; migrating to `HttpSecurity.logout().method(HttpMethod.POST)` with CSRF enabled eliminates this.
