# Chapter 4 — Security 1.4: Inside the New `SecurityFilterChain`

In Javache 1.3, there was **no filter chain**. Security lived exclusively inside a single `InterceptorAdapter` (`SecurityInterceptor`) configured by a flat `SecurityConfig` object (which only supported `SecuredArea` regexes, one `loginURL`/`logoutURL`, and `@PreAuthorize` on controllers). Building stateless JWT APIs, CORS, CSRF, HTTP Basic, custom JSON 401/403 responses, or method security on `@Service` classes required manual workarounds.

Javache & Summer 1.4 introduces a Spring Security-inspired **`SecurityFilterChain` + `HttpSecurity`** pipeline — while keeping legacy `SecurityConfig` (`@Deprecated`) 100% backwards-compatible.

---

## 1. How a Filter Chain Works

A `SecurityFilter` is a 1-method functional interface:

```java
@FunctionalInterface
public interface SecurityFilter {
    void doFilter(HttpSoletRequest request,
                  HttpSoletResponse response,
                  SecurityFilterChainContext chain) throws Exception;
}
```

Every filter receives the request, response, and `chain` (the rest of the pipeline). It can:
- **Mutate headers or populate `UserDetailsContextHolder`** and call `chain.doFilter(request, response)` to continue to the next filter (and eventually the Summer controller).
- **Short-circuit the request** by writing a response (`401`, `403`, `204` CORS preflight, or `303` redirect) and **returning without calling `chain.doFilter(...)`** — preventing any downstream filter, interceptor, or controller from ever executing.

Inside `SecurityFilterChain.execute(request, response, terminalHandler)`:
- `invokeAt(index, ...)` invokes `filters.get(index).doFilter(req, res, (r, s) -> invokeAt(index + 1, ...))`.
- Only if **every** filter calls `chain.doFilter(...)` does execution reach `terminalHandler` (Summer's `InterceptorInvokerService` → Controller invocation in `RequestProcessorImpl`, or returning `true` to allow Toyote to stream a static file in `SummerResourceAccessGuard`).

---

## 2. Exact Filter Execution Order (`HttpSecurity.build()`)

When you declare a `@Bean SecurityFilterChain securityFilterChain(HttpSecurity http)`, `HttpSecurity` (`@Component(lifespan = PROTOTYPE)`) assembles an immutable, ordered chain:

```mermaid
flowchart TD
    IN["Incoming Request\n(from RequestProcessorImpl OR SummerResourceAccessGuard)"]
    F1["1. SecurityHeadersFilter\nX-Content-Type-Options: nosniff\nX-Frame-Options: DENY\nReferrer-Policy: strict-origin-when-cross-origin"]
    F2["2. CorsSecurityFilter (if .cors() enabled)\nValidates Origin, attaches CORS headers;\nshort-circuits OPTIONS preflight with 204 (or 403)"]
    F3["3. CsrfSecurityFilter (if .csrf().enable() called)\nSafe methods: sets XSRF-TOKEN cookie;\nMutating methods: verifies X-XSRF-TOKEN / _csrf via MessageDigest.isEqual"]
    F4["4. LogoutSecurityFilter (if .logout() enabled)\nMatches logout URL & HTTP method -> principal.logout(request) -> redirect"]
    F5["5. HttpBasicAuthenticationFilter (if .httpBasic() enabled)\nDecodes Authorization: Basic, checks UserDetailsService + PasswordEncoder\n(runs dummy BCrypt check on missing user to resist timing oracles)"]
    FC["Custom Filters\naddFilterBefore(myJwtFilter, AuthorizationFilter.class)\nor addFilterAfter(...)"]
    F6["6. AuthorizationFilter\nEvaluates ordered AntPathMatcher rules (first match wins):\npermitAll -> continue | denyAll -> 403 | authenticated/hasRole -> 401 or 403"]
    TERM["Terminal Handler\n(Summer Interceptors + Controller, OR Toyote static file stream)"]

    IN --> F1 --> F2 --> F3 --> F4 --> F5 --> FC --> F6 --> TERM
```

### Why This Exact Order Matters

1. **`SecurityHeadersFilter` runs first** so even error responses (`401`, `403`) carry defensive browser headers.
2. **`CorsSecurityFilter` runs before CSRF and Auth** so browser `OPTIONS` preflight requests (which browsers send *without* cookies or `Authorization` headers!) succeed with `204 No Content` instead of failing with `401`. Also, `CorsConfiguration.validate()` fails fast at startup if you accidentally combine `allowedOrigins("*")` with `allowCredentials(true)`.
3. **`CsrfSecurityFilter` runs BEFORE `LogoutSecurityFilter`** so `POST /logout` is protected against Logout CSRF attacks whenever CSRF is enabled.
4. **Custom authentication filters** (like JWT / API-key filters registered via `.addFilterBefore(jwtFilter, AuthorizationFilter.class)`) populate `UserDetailsContextHolder` right before `AuthorizationFilter` evaluates URL rules.
5. **Default hidden-file protection:** `HttpSecurity`'s constructor automatically prepends a `denyAll()` rule for `/META-INF/**` and `/application.properties` so sensitive metadata can never be exposed statically.

---

## 3. Stateless vs. Stateful Modes (`SessionCreationPolicy`)

- **`SessionCreationPolicy.STATELESS`:**
  - `RequestProcessorImpl` clears `request.setSession(null)` before the chain runs and skips loading/persisting session attributes.
  - Broccolina's `SessionManagementServiceImpl` sees `request.getSession() == null` and emits **zero `Set-Cookie: JAVACHE_SESSION_ID` headers**.
  - Ideal for JWT / Bearer / API-key REST services.
- **`SessionCreationPolicy.IF_REQUIRED` (default) / `ALWAYS`:**
  - Loads existing `UserDetails` from `HttpSession` into `UserDetailsContextHolder` before the chain runs.
  - Never emits a `JAVACHE_SESSION_ID` cookie on anonymous requests that don't store session state.
  - Automatically sets `HttpOnly; SameSite=Lax` (and `Secure` whenever `X-Forwarded-Proto: https` is present).
  - **Session Fixation Defense:** Calling `principal.login(user, request)` invalidates the old session, allocates a fresh random session ID, stores `user`, and emits the new cookie. Calling `principal.logout(request)` invalidates the session and expires the cookie (`Max-Age=0`).

---

## 4. Method-Level Security & `@AuthenticationPrincipal`

1. **Controllers (`SecurityInterceptor`):** Evaluates `@PreAuthorize(AuthorizationType.LOGGED_IN | ANONYMOUS | ANY, role = "...", roles = {"ADMIN", "MOD"})` on controller methods and classes. When `SecurityFilterChain` is configured, rejections invoke the chain's configured `AuthenticationEntryPoint` (401/redirect) and `AccessDeniedHandler` (403).
2. **Service Layer (`PreAuthorizeAspectHandler`):** A Magic-IoC AOP `ServiceMethodAspectHandler<PreAuthorize>` automatically enforces `@PreAuthorize` on any non-controller `@Service` or `@Component` method, throwing `UnauthorizedException` if the caller lacks the required role(s).
3. **`@AuthenticationPrincipal`:** Injects the authenticated `UserDetails` (or your concrete `User` subclass) directly as a controller method parameter without casting `principal.getUser()`.
4. **Role normalization (`Principal.hasRole` / `hasAnyRole`):** Matches both `"ADMIN"` and `"ROLE_ADMIN"` seamlessly so existing 1.3 apps and Spring-style apps both work naturally.

---

## 5. Coexistence with Legacy 1.3 `SecurityConfig`

Existing 1.3 apps (like `mishmash` and `tttjavache`) declare `@Bean SecurityConfig` and **do not** declare a `SecurityFilterChain`:
- `RequestProcessorImpl` detects `securityFilterChain == null` and runs Summer's interceptor chain directly (where `SecurityInterceptor` enforces `SecurityConfig` fail-closed with normalized paths).
- `DispatcherSolet` still registers `SummerResourceAccessGuard` using `SecurityConfig`, so legacy `SecuredArea`s automatically protect Toyote static files too!
- You can migrate apps from `SecurityConfig` to `SecurityFilterChain` one app at a time at your own pace.
