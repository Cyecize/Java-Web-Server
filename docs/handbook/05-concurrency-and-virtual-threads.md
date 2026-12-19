# Chapter 5 — Concurrency, Virtual Threads & Request Context Isolation

In Javache 1.3, `DispatcherSolet.service(HttpSoletRequest, HttpSoletResponse)` had the `synchronized` keyword on the method signature. Why did 1.3 need that lock, why was it a bottleneck, and how does 1.4 guarantee **100% request isolation** without it?

---

## 1. Why 1.3 Required `synchronized` on `DispatcherSolet.service()`

In Summer 1.3:
- `HttpSoletRequest`, `HttpSoletResponse`, `HttpSession`, `Model`, `BindingResult`, `RedirectAttributes`, and `SESSION`-scoped beans were held as **single shared slots** inside the application's single `DependencyContainer`.
- On every incoming request, Summer called `dependencyContainer.update(HttpSoletRequest.class, request)` and `dependencyContainer.reload(Model.class)` — literally **mutating the global container** for every request!
- Additionally, 8 of Summer's 10 built-in `ConstraintValidator`s (`@Min`, `@Max`, `@MinLength`, `@MaxLength`, `@RegEx`, `@FieldMatch`, `@MediaType`, `@BooleanExactValue`) were `@Component` singletons with mutable instance fields populated by `initialize(annotation)` before `isValid(value)`!
- Without `synchronized` on `DispatcherSolet.service()`, two concurrent requests would overwrite each other's `HttpSoletRequest`, `Model`, `Principal`, and `@Min`/`@Max` thresholds. With `synchronized`, one slow 10-second request blocked *every* other Summer user on the server!

---

## 2. How Javache & Summer 1.4 Eliminated `synchronized` Completely

Javache 1.4 solves concurrency across four coordinated layers:

```mermaid
flowchart TD
    subgraph T1["Virtual Thread #1 (Alice: POST /orders)"]
        RC1["ThreadLocal RequestContext #1\n- HttpSoletRequest #1\n- HttpSoletResponse #1\n- Map: Model #1, BindingResult #1, RedirectAttributes #1"]
        UD1["ThreadLocal UserDetails #1\n(Alice)"]
        CV1["Stack-local Validators\nMinConstraint #1, MaxConstraint #1\n(PROTOTYPE + getNewInstance)"]
    end

    subgraph T2["Virtual Thread #2 (Bob: GET /slow)"]
        RC2["ThreadLocal RequestContext #2\n- HttpSoletRequest #2\n- HttpSoletResponse #2\n- Map: Model #2, BindingResult #2, RedirectAttributes #2"]
        UD2["ThreadLocal UserDetails #2\n(Bob)"]
        CV2["Stack-local Validators\nMinConstraint #2, MaxConstraint #2\n(PROTOTYPE + getNewInstance)"]
    end

    subgraph Shared["Shared Singleton App Beans (Read-Only After Startup)"]
        CTRL["@Controller / @RestController\n(injects Magic-IoC ScopeProvider Proxies)"]
        SESS["HttpSessionStorage (ConcurrentHashMap)\nSession A -> Alice's SESSION beans\nSession B -> Bob's SESSION beans"]
    end

    CTRL -->|"PlatformRequestScopeProvider /\nRequestScopeProvider"| RC1
    CTRL -->|"PlatformRequestScopeProvider /\nRequestScopeProvider"| RC2
    CTRL -->|"Principal -> UserDetailsContextHolder"| UD1
    CTRL -->|"Principal -> UserDetailsContextHolder"| UD2
    CTRL -->|"SessionScopeProvider -> DefaultSessionFactory"| SESS
```

### Layer 1 — Per-Connection Java 25 Virtual Threads (`ServerImpl`)
- Each accepted TCP socket runs on its own Virtual Thread (`Thread.ofVirtual().name("javache-conn-", 0)`), bounded by a `Semaphore(MAX_CONCURRENT_CONNECTIONS)`.
- `DispatcherSolet.hasIntercepted` and `BaseHttpSolet.hasIntercepted` moved from a shared `boolean` field to `ThreadLocal<Boolean>`, always cleaned up via `solet.afterService()` in `SoletDispatcher`'s `finally` block.

### Layer 2 — Thread-Local `RequestContext` + Magic-IoC 3.0 `ScopeProvider` Proxies
- At the entry of `RequestProcessorImpl.processRequest(request, response)`:
  1. Creates a brand-new `RequestContext(request, response)` and stores it in `RequestContextHolder` (`ThreadLocal<RequestContext>`).
  2. In a guaranteed `finally` block, calls `RequestContextHolder.clear()` (which removes both `RequestContextHolder` and `UserDetailsContextHolder`).
- At startup, `ComponentScopeHandler` binds three Magic-IoC 3.0 `ScopeProvider`s onto every scoped bean so singletons (like `@Controller`, `@Service`, `TemplateRenderingTwigService`) receive **immutable proxies** that dynamically resolve the calling thread's instance on every method call:
  1. **`PlatformRequestScopeProvider`** — backs `HttpSoletRequest`, `HttpSoletResponse`, and `HttpSession` directly from `RequestContextHolder.getContext()`.
  2. **`RequestScopeProvider`** — backs every `ServiceLifeSpan.REQUEST` bean (`Model`, `ModelAndView`, `RedirectAttributes`, `BindingResultImpl`, `RedirectedBindingResult`, `SecurityInterceptor`, and any user `@Component(lifespan = REQUEST)`). Each bean is lazily created at most once per request inside `RequestContext.requestScopedBeans` and discarded automatically when the request ends.
  3. **`SessionScopeProvider` + `DefaultSessionFactory`** — backs every `ServiceLifeSpan.SESSION` bean by storing each user's bean instance directly inside that user's own `HttpSession` attribute map (using `synchronized (session)` only on that individual user's session during first creation). When the session invalidates or expires, its beans are garbage-collected automatically (zero memory leak!), and in `STATELESS` mode (`session == null`) it safely falls back to `objectFactory.get()`.

### Layer 3 — Double-Isolated Constraint Validators & JTwig Safety
- **Constraint Validators (`ObjectValidationServiceImpl`):**
  1. All 8 stateful built-in validators are annotated `ServiceLifeSpan.PROTOTYPE`.
  2. Even better, `ObjectValidationServiceImpl` explicitly calls `dependencyContainer.getNewInstance(constraint.validatedBy())` on **every** validation check — so even a custom user `ConstraintValidator` that forgets `ServiceLifeSpan.PROTOTYPE` gets a fresh, stack-confined instance per check!
- **JTwig Templates & Functions (`TemplateRenderingTwigService`):**
  - All 4 built-in JTwig functions (`path`, `url`, `hasRole`, `fieldErrors`) delegate through the `PlatformRequestScopeProvider` / `RequestScopeProvider` / `Principal` proxies — never capturing a raw request object.
  - `TemplateRenderingTwigService.render()` explicitly clears JTwig 5.87's `RenderContextHolder.remove()` and `EnvironmentHolder.remove()` (`InheritableThreadLocal`) in a `finally` block so a template error can never leak a `Model` or `UserDetails` onto subsequent Keep-Alive requests on that Virtual Thread.
  - `templateCache` is a `ConcurrentHashMap`.

### Layer 4 — Same-Session Concurrency Protection (No Lost Updates!)
What happens when **the same browser** fires two simultaneous requests on the same `HttpSession` (for example, a slow `GET /dashboard` and a fast `POST /logout` or `POST /form` failing validation)?
- `HttpSessionImpl` stores attributes in a `ConcurrentHashMap`.
- `RequestProcessorImpl` only writes `SESSION_USER_DETAILS_KEY` back to the session if **this request** actually modified `Principal` (`setUser`/`login`/`logout`) — so a slow `GET` finishing later can **never** overwrite a concurrent logout or role change!
- `Model` and `RedirectedBindingResult` defensively copy and atomically consume flash attributes (`REDIRECT_ATTRIBUTES_SESSION_ID` / `BINDING_ERRORS_SESSION_ID`) on read, and `RequestProcessorImpl` only writes them when non-empty — so a concurrent background AJAX `GET` can **never** wipe out a form's redirect errors!

---

## 3. Rules for Writing Thread-Safe Summer 1.4 Apps

Because controllers and services now run truly concurrently:
1. **Keep `@Controller`, `@RestController`, and `@Service` beans stateless** — inject dependencies via `private final` fields, never store per-request data (like `currentUser` or `lastQuery`) in mutable fields on a singleton.
2. **Use `ServiceLifeSpan.REQUEST` or `ServiceLifeSpan.SESSION`** for stateful per-request/per-user beans (note: `@Bean` methods using `REQUEST`/`SESSION` scope must return an interface or non-final class — Magic-IoC 3.0 fails fast on `final` classes/records).
3. **Database transactions (`EntityManager` / JDBC `Connection`):** Store active transactions in a `ThreadLocal` (just like `TransactionContext` in `mishmash` and `tttjavache`), never in a singleton field.
4. **Custom `DataAdapter`s, `InterceptorAdapter`s, and `@TemplateService`s:** Keep them stateless (or scope them as `REQUEST`/`SESSION` rather than `PROTOTYPE`, since their references are resolved once at startup).
5. **Async methods (`@Async`):** `AsyncAspectHandler` propagates a snapshot of the caller's `UserDetails` into the child Virtual Thread and clears it in `finally`; do not touch `HttpSoletRequest` or `HttpSoletResponse` from inside an `@Async` method because the HTTP exchange may already have completed.
