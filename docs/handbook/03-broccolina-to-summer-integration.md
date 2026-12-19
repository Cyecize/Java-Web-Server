# Chapter 3 — Broccolina & How Summer MVC Takes Over

Developers often understand how a raw HTTP server works and how an MVC controller works, yet find the **seam in between** mysterious: *how does a raw `HttpRequest` become a Summer `@RestController` method call with injected services, validated DTOs, and a rendered JTwig page?*

This chapter walks straight across that seam — class by class, method by method.

---

## 1. How Broccolina Discovers and Loads Webapps

**Module:** `src/broccolina-request-handler`

Broccolina's entry point is `SoletDispatcher` (a `RequestHandler` with default `order = 2`). During server startup, `SoletDispatcher.init()` creates a `SoletConfig` containing three platform objects:
1. `SOLET_CONFIG_SESSION_STORAGE_KEY` — the shared `HttpSessionStorage`
2. `SOLET_CONFIG_SERVER_CONFIG_SERVICE_KEY` — `JavacheConfigService`
3. `SOLET_CONFIG_DEPENDENCY_CONTAINER_KEY` — the request handlers' Magic-IoC container

Then `ApplicationLoadingServiceImpl.loadApplications(soletConfig)` invokes `ApplicationScanningService.findSoletClasses()`:

- **Standalone Mode (`ApplicationScanningServiceImpl`):**
  1. Lists all `*.jar` files in `webapps/` (e.g., `ROOT.jar`, `blog.jar`).
  2. Extracts each JAR via `JarFileUnzipServiceImpl` (with Zip Slip canonical-path protection!).
  3. Builds an isolated `URLClassLoader` per app containing `[webapps/<app>/classes/, webapps/<app>/lib/*.jar, <server>/lib/*.jar]` with parent `IoC.getApiClassLoader()` (`api/*`).
  4. Walks `classes/` and inspects every `.class` file using `Class.forName(name, false, classLoader)` (no premature static initializers!), skipping interfaces, abstract classes, `META-INF`, `module-info`, and `package-info`.
  5. Collects every concrete class assignable to `HttpSolet`.
- **Embedded Mode (`EmbeddedApplicationScanningService`):**
  1. Scans the running application's own classpath/JAR (optionally restricted by `EMBEDDED_SCAN_PACKAGE` for tests) and collects every concrete `HttpSolet` implementation.

For each discovered `HttpSolet` class (for example, your `public class StartUp extends DispatcherSolet`):
1. `ApplicationLoadingServiceImpl.loadSolet(...)` instantiates it via its no-arg constructor and reads `@WebSolet("/*")` (inherited from `DispatcherSolet`).
2. Computes its route prefix (`/*` for the `MAIN_APP_JAR_NAME` / embedded app, or `/<appName>/*` for secondary standalone webapps).
3. Clones `SoletConfig` and enriches it with app-specific `SOLET_CONFIG_ASSETS_DIR`, `SOLET_CFG_WORKING_DIR`, `SOLET_CONFIG_LOGGER`, and `SOLET_CONFIG_APP_NAME_PREFIX` (`contextPath`).
4. Sets `Thread.currentThread().setContextClassLoader(soletClass.getClassLoader())` and calls **`soletInstance.init(soletConfigCopy)`**!
5. Stores the initialized Solet in `SoletCandidateFinderImpl`.

---

## 2. Inside `DispatcherSolet.init()`: How Summer Boots Itself

**Files:**
- `src/summer-mvc-framework/src/main/java/com/cyecize/summer/DispatcherSolet.java`
- `src/summer-mvc-framework/src/main/java/com/cyecize/summer/SummerAppRunner.java`
- `src/summer-mvc-framework/src/main/java/com/cyecize/summer/areas/startup/util/MagicConfigurationProducer.java`

When Broccolina calls `solet.init(soletConfig)` on your `DispatcherSolet` subclass, Summer performs 7 clean startup steps:

1. **Load App Config:** `UserConfigServiceImpl` reads your `application.properties` (and merges Javache config + environment variables).
2. **Configure Magic-IoC (`MagicConfigurationProducer`):**
   - Registers Summer's custom service annotations (`@Controller`, `@RestController`, `@Service`, `@Component`, `@BeanConfig`, `@TemplateService`, etc.).
   - Registers Summer's built-in framework classes (`Model`, `ModelAndView`, `RedirectAttributes`, `Principal`, `BindingResultImpl`, `RedirectedBindingResult`, `ObjectMapperBean`, `HttpSecurity`, `PreAuthorizeAspectHandler`, `SecurityInterceptor`, `TemplateRenderingTwigService`, and all 10 validation constraints).
   - Auto-bridges optional Jakarta / JSR-330 annotations (`jakarta.inject.Inject` → `@Autowired`, `jakarta.inject.Named` → `@NamedInstance`) when present on the classpath (used by MapStruct!).
   - Attaches `ComponentScopeHandler` (which binds `PlatformRequestScopeProvider`, `RequestScopeProvider`, and `SessionScopeProvider` onto scoped beans!).
   - Calls your optional `configureIoC(MagicConfiguration)` hook.
3. **Run Magic-IoC (`SummerAppRunner.run`):** Scans your application classes, processes all `@Import` / `@Enable*` annotations, runs all `ServiceRegistrar`s and `ServicePostProcessor`s, instantiates all services & `@Bean`s, and returns a `SummerAppContext` containing the `DependencyContainer` and a map of compiled `ActionMethod`s grouped by HTTP method (`GET`, `POST`, `PUT`, `DELETE`, ...).
4. **Wire `ActionMethod`s & Helpers:**
   - Configures Jackson's `ObjectMapper` with `JavaTimeModule` and `ObjectMapperHandlerInstantiator` (so `@ConvertedBy` custom deserializers can inject Summer beans!).
   - Resolves the active `TemplateRenderingService` (preferring any user-provided implementation over `TemplateRenderingTwigService`, and initializing `Java25SafeJtwigReflection`).
   - Builds `RequestProcessorImpl` with `ActionMethodInvokingServiceImpl`, `ActionMethodResultHandlerImpl`, `InterceptorInvokerServiceImpl`, and any registered `SecurityFilterChain`.
5. **Register Static File Guard:** If a `SecurityFilterChain` or `SecurityConfig` bean exists, registers `SummerResourceAccessGuard` into `ResourceAccessGuardRegistry`.
6. **Bootstrap WebSockets:** If `@EnableWebSocket` was present, runs `WebSocketBootstrap.initialize(...)`.
7. **Publish & Notify:** Marks `hasInitialized = true` and invokes your `onApplicationLoaded()` hook.

---

## 3. Request Handoff: `SoletDispatcher` → `DispatcherSolet` → Controller → Response

Now trace a live HTTP request (`POST /api/orders/42`) crossing from Broccolina into Summer:

```mermaid
sequenceDiagram
    participant Broc as Broccolina SoletDispatcher (order = 2)
    participant Sess as SessionManagementServiceImpl
    participant DS as Summer DispatcherSolet
    participant RP as RequestProcessorImpl
    participant SFC as SecurityFilterChain
    participant INT as InterceptorInvokerService
    participant INV as ActionMethodInvokingService
    participant VAL as ObjectValidationService
    participant RES as ActionMethodResultHandler

    Broc->>Broc: Wrap HttpRequest -> HttpSoletRequest\nFind matching Solet (DispatcherSolet)
    Broc->>Sess: initSessionIfExistent(request)
    Broc->>Broc: Register beforeHeadersCommit hook:\nsendSessionIfExistent(request, response)
    Broc->>DS: solet.service(request, response)
    DS->>RP: processRequest(request, response)
    RP->>RP: Bind ThreadLocal RequestContext\nLoad UserDetails from session (unless STATELESS)
    RP->>SFC: execute(request, response, terminalHandler)
    SFC->>INT: preHandle(req, res, dependencyContainer) [global interceptors]
    INT->>INV: findAction(request) [precompiled regex match, HEAD->GET fallback]
    INV-->>INT: ActionMethod
    RP->>INT: preHandle(req, res, actionMethod) [method interceptors, @PreAuthorize]
    RP->>INV: invokeMethod(actionMethod, request)
    INV->>INV: Resolve params: @PathVariable, @RequestParam,\n@RequestBody, @RequestHeader, @CookieValue,\n@AuthenticationPrincipal, Model, Principal, Binding Models
    INV->>VAL: Validate @Valid models & constrained params\n(fresh PROTOTYPE validators via getNewInstance!)
    INV->>INV: Invoke Controller Method (and AOP aspects!)
    INV-->>RP: ActionInvokeResult
    RP->>RES: handleActionResult(result)\n(ResponseEntity / JSON / FileResponse / JTwig / Redirect)
    RP->>INT: postHandle(req, res, result, model)
    RP->>RP: Persist modified UserDetails & non-empty flash attrs\nfinally: RequestContextHolder.clear()
    DS-->>Broc: hasIntercepted() == true (ThreadLocal removed in afterService)
    Broc->>Broc: response.getOutputStream().write()\n(triggers beforeHeadersCommit -> Set-Cookie!)
    Broc->>Sess: clearInvalidSessions()
```

### Key Details Inside Each Stage

1. **Lazy Session Cookie Persistence (`beforeHeadersCommit`):**
   - `SessionManagementServiceImpl.initSessionIfExistent(request)` looks up an existing valid `HttpSession` from the `JAVACHE_SESSION_ID` cookie (or prepares an unstored `HttpSessionImpl`).
   - Broccolina registers a `beforeHeadersCommit` callback on `SoletOutputStream`.
   - When the response headers are about to be written, `sendSessionIfExistent(...)` checks:
     - If `request.getSession() == null` (e.g., `STATELESS` security): writes **zero** `Set-Cookie` headers.
     - If the session is brand-new and completely empty: writes **zero** `Set-Cookie` headers (no session spam for anonymous bots!).
     - If the session has attributes (e.g., logged-in user): stores it in `HttpSessionStorage` and emits `Set-Cookie: JAVACHE_SESSION_ID=<id>; Path=/; Max-Age=...; HttpOnly; SameSite=Lax` (plus `; Secure` when `X-Forwarded-Proto: https`).
     - If the session was invalidated (`principal.logout(request)`): emits an expired cookie (`Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT`).
2. **Routing & Parameter Resolution (`ActionMethodInvokingServiceImpl`):**
   - Routes are precompiled into `Pattern`s at startup by `PathFormatter` (supporting `{id}`, `{user_id}`, `{*filepath}` catch-alls, and raw regex segments for backwards compatibility).
   - If a `HEAD` request finds no `@HeadMapping`, Summer automatically falls back to a matching `@GetMapping` (and `Http1ResponseWriter` suppresses the body!).
   - Parameters are bound automatically in priority order: `@AuthenticationPrincipal`, `@RequestBody` (Jackson JSON), `@RequestHeader`, `@CookieValue`, `@PathVariable`, `@RequestParam`, IoC-managed services (`Model`, `Principal`, `BindingResult`, `RedirectAttributes`, `HttpSoletRequest`, `HttpSoletResponse`, `HttpSession`), custom `DataAdapter`s, and form/JSON binding models (`ObjectBindingServiceImpl`).
3. **Validation (`ObjectValidationServiceImpl`):**
   - Validates both `@Valid` binding model fields and directly annotated controller parameters (`@Min`, `@Max`, `@NotNull`, `@NotEmpty`, `@MinLength`, `@MaxLength`, `@RegEx`, `@FieldMatch`, `@MediaType`, `@BooleanExactValue`, or custom `@Constraint` validators).
   - Always creates a fresh validator via `dependencyContainer.getNewInstance(constraint.validatedBy())` so stateful validator fields can **never** leak across concurrent threads.
4. **Result Handling (`ActionMethodResultHandlerImpl`):**
   - `ResponseEntity<T>` → sets status, headers, and serializes body (JSON or raw text/bytes).
   - `FileResponse` → delegates to `FileResponseWriter` (RFC 5987 UTF-8 `Content-Disposition`, `ETag`/`304`, `Range`/`206`/`416`, or chunked stream).
   - `ModelAndView` (or `"template:..."` / `"redirect:..."`) → redirects (`303 See Other`) or renders via the active `TemplateRenderingService` (`TemplateRenderingTwigService` by default).
   - `@RestController` / `JsonResponse` / non-String objects → serialized as `application/json; charset=UTF-8` via Jackson.
   - Exceptions → matched against `@ExceptionListener` methods (stored as per-request flash service in `RequestContext`), or handled safely by `RequestProcessorImpl.whitePageException(...)` (HTML-escaped, and stack trace suppressed when `JAVACHE_PRINT_EXCEPTIONS=false`).

---

## 4. How `@Enable*` Integrations Work

People also ask: *how do annotations like `@EnableMapStruct`, `@EnableAsync`, `@EnableScheduling`, and `@EnableWebSocket` plug into Summer without hardcoding every third-party library into Summer's core?*

They all use **Magic-IoC 3.0's `@Import` + SPI mechanism** (explained in full in the [Magic-IoC 3.0 Handbook](https://github.com/Cyecize/Magic-IoC-Container/blob/master/docs/handbook/README.md)):

| Annotation | What `@Import(...)` Pulls In | How It Hooks Into Summer |
|---|---|---|
| **`@EnableWebSocket`** | `WebSocketBootstrap` (`@Service`) | Imported directly into Magic-IoC; `DispatcherSolet.init()` invokes `initialize(...)` to register all `WebSocketConfigurer` beans into `WebSocketEndpointRegistry`. |
| **`@EnableMapStruct`** | `MapStructServiceRegistrar` (`ServiceRegistrar`) | Scans compiled `*Impl` classes whose base interface carries `Lorg/mapstruct/Mapper;` (or Jakarta/JSR-330 annotations) and registers them into Magic-IoC — automatically wiring `@Inject` constructor dependencies! |
| **`@EnableAsync`** | `AsyncAspectHandler` (`@Service`, `ServiceMethodAspectHandler<Async>`) | Imported directly into Magic-IoC; intercepts `@Async` methods via Magic-IoC ByteBuddy AOP, captures the caller's read-only `UserDetails` snapshot, runs on a Java 25 Virtual Thread, and shuts down on `@PreDestroy`. |
| **`@EnableScheduling`** | `ScheduledTaskPostProcessor` (`@Service`, `ServicePostProcessor`) | Imported directly into Magic-IoC; scans initialized beans via `postProcessAfterInitialization` for `@Scheduled` methods, schedules them on a managed `ScheduledExecutorService` (dispatching fixed-rate runs on Virtual Threads), and cancels/shuts down cleanly on `@PreDestroy`. |

To build your own integration (e.g., `@EnableCaching`), you simply put `@Import(MyAspectOrRegistrar.class)` on your custom annotation and implement `ServiceMethodAspectHandler`, `ServicePostProcessor`, `ServiceRegistrar`, or a plain `@Service`!
