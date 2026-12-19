# Migration Guide: Javache 1.3 → 1.4 (Java 25 LTS)

## Option A — Drop-In 1.3 Migration (Stay on Java 11, Drop Local `lib/*.jar`)

If you want to remove binary JARs from an existing Java 11 app *without* upgrading Java or framework code yet, all original `1.3` artifacts and `ioc:2.0` are archived on `https://mvn.cyecize.fun/releases`:

1. Delete `lib/javache-embedded-1.3.jar` and `lib/summer-1.3.jar` from your project.
2. Add the repository to `pom.xml`:
   ```xml
   <repositories>
       <repository>
           <id>cyecize-releases</id>
           <url>https://mvn.cyecize.fun/releases</url>
       </repository>
   </repositories>
   ```
3. Replace `<scope>system</scope>` dependencies with normal compile dependencies:
   ```xml
   <dependency>
       <groupId>com.cyecize</groupId>
       <artifactId>javache-embedded</artifactId>
       <version>1.3</version>
   </dependency>
   <dependency>
       <groupId>com.cyecize</groupId>
       <artifactId>summer</artifactId>
       <version>1.3</version>
   </dependency>
   ```
4. Remove `<manifestEntries><Class-Path>lib/summer-1.3.jar ...</Class-Path></manifestEntries>` from `maven-jar-plugin` and `COPY lib ./lib` from your `Dockerfile`.

---

## Option B — Full Upgrade to Javache & Summer 1.4 (Java 25 LTS)

### 1. Update `pom.xml` to Java 25 LTS & `1.4`

- Change `<maven.compiler.release>25</maven.compiler.release>` and configure `maven-compiler-plugin:3.14.0` with `<parameters>true</parameters>`.
- Bump `com.cyecize:javache-embedded` and `com.cyecize:summer` to `<version>1.4</version>`.
- If using **Lombok**, bump to `1.18.48` and declare it in `maven-compiler-plugin`'s `<annotationProcessorPaths>` (alongside `hibernate-jpamodelgen` or `mapstruct-processor` if used).
- If using **Hibernate 5.6**, add an explicit dependency on `net.bytebuddy:byte-buddy:1.17.5` so Hibernate doesn't pull Java-11-era ByteBuddy `1.12.7`.
- If using **Log4j 2**, switch `log4j-slf4j-impl` to `log4j-slf4j2-impl` (`2.24.3`) to match SLF4J 2.x.

### 2. Update `Dockerfile` to Java 25 LTS

```dockerfile
FROM maven:3.9.12-eclipse-temurin-25-alpine AS builder
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline || true
COPY src ./src
RUN mvn -B -q -DskipTests clean package

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
COPY --from=builder /build/target/*.jar /app/app.jar
COPY --from=builder /build/target/lib /app/lib
EXPOSE 8000
ENTRYPOINT ["sh", "-c", "exec java --add-opens java.base/java.time=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.math=ALL-UNNAMED --add-opens java.base/java.text=ALL-UNNAMED $JAVA_OPTS -jar /app/app.jar"]
```

### 3. Breaking & Behavioral Changes to Watch For

| Area | 1.3 Behavior | 1.4 Behavior & Migration Action |
|---|---|---|
| **Concurrency** | `DispatcherSolet.service()` was `synchronized` (serialized all requests) | Truly concurrent on Virtual Threads! Verify custom `@Service`/`@Component` singletons don't store per-request state in mutable instance fields (use `ServiceLifeSpan.REQUEST` or `ThreadLocal`, e.g., `TransactionContext`). |
| **Session Cookies** | Plain `JAVACHE_SESSION_ID` (readable via JS `document.cookie`) | Now `HttpOnly; SameSite=Lax` (plus `Secure` behind `X-Forwarded-Proto: https`) and persisted lazily. JS cannot read `JAVACHE_SESSION_ID` — migrate any cookie-reading WebSocket hacks to native 1.4 WebSockets! |
| **HTTP Headers** | Case-sensitive `Map<String, String>` | Case-insensitive lookup (`getHeader("content-type")` == `getHeader("Content-Type")`). |
| **Static Security** | Required swapping `TOYOTE_RESOURCE_HANDLER_ORDER` vs `BROCCOLINA_SOLET_DISPATCHER_ORDER` | `SummerResourceAccessGuard` always protects static files regardless of order. Remove manual order swaps. |
| **Query & Path `+`** | `URLDecoder.decode` turned `+` in URL paths into spaces | RFC 3986 compliant: `+` is preserved in paths and decoded as space in form/query strings. |
| **SecurityConfig** | Primary security API | Still works (`@Deprecated(since = "1.4")`), fail-closed. Migrate incrementally to `@Bean SecurityFilterChain` + `HttpSecurity` and call `principal.login(user, request)` for session-ID rotation. |
| **WebSockets** | External `org.java-websocket` on a separate port (`8090`) + `?token=` | Remove external library & port. Annotate `DispatcherSolet` with `@EnableWebSocket`, add a `WebSocketConfigurer` at `/ws`, and connect frontend to `ws(s)://<same-host>/ws`. |
| **Angular / SPA Hosting** | Custom catch-all controller returning `index.html` | Replace with `SPA_ENABLED=true`, `SPA_INDEX_FILE=/index.html`, `SPA_EXCLUDE_PREFIXES=/api,/ws`, `STATIC_RESOURCE_DIRS=/app/dist`. |
