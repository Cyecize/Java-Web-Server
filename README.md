# Javache Web Server & Summer MVC Framework (1.4 — Java 25 LTS)

A modular, pure-Java 25 HTTP/1.1 & WebSocket web server platform and Spring-inspired MVC framework — built from the ground up with zero servlet-container dependencies (no Tomcat, Netty, Jetty, or Undertow).

| Component | Artifact (`com.cyecize:*`) | Role |
|---|---|---|
| **Javache HTTP API** | `http:1.4` | Case-insensitive HTTP/1.1 request/response models, RFC 6265 cookies, `HttpResponseWriter` SPI |
| **Javache Solet API** | `solet:1.4` | Servlet-like `HttpSolet`, `SoletOutputStream` (buffered & automatic chunked streaming) |
| **Javache Core API** | `javache-api:1.4` | `RequestHandler`, `ResourceAccessGuard`, `JavacheConfigValue`, `IoC` bridge |
| **Javache Web Server Core** | `javache:1.4` | Bounded Java 25 Virtual Threads TCP server, Keep-Alive loop, graceful shutdown |
| **Toyote** | `toyote:1.4` | Hardened HTTP/1.1 parser (chunked, multipart, anti-smuggling), static/SPA serving (`ETag`/`304`, `Range`/`206`, `gzip`) |
| **Broccolina** | `broccolina:1.4` | Webapp loader, `SoletDispatcher`, hardened `HttpOnly`/`SameSite`/`Secure` sessions |
| **Javache WebSocket** | `javache-websocket:1.4` | Pure-Java RFC 6455 WebSocket engine on the main HTTP port with CSWSH Origin defense |
| **Javache Embedded** | `javache-embedded:1.4` | Embeddable server (`JavacheEmbedded.startServer` / `startServerAsync` with ephemeral port 0) |
| **Summer MVC** | `summer:1.4` | MVC + REST (`@RestController`, `ResponseEntity`), `SecurityFilterChain`, JTwig on Java 25, `FileResponse`, `@Enable*` plugins |
| **Standalone Dist** | `javache-dist:1.4` (`zip`) | Ready-to-run standalone server (`bin/`, `api/`, `lib/`, `config/`, `webapps/`, `StartJavache.sh`/`.bat`) |

Powered by **[Magic-IoC-Container 3.0](https://github.com/Cyecize/Magic-IoC-Container)** (`com.cyecize:ioc:3.0`).

---

## Maven Repository (`https://mvn.cyecize.fun`)

Both **1.4 (Java 25 LTS)** and legacy **1.3 (Java 11)** artifacts are published to `https://mvn.cyecize.fun/releases` (anonymous read-only access):

```xml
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
        <version>1.4</version>
    </dependency>
    <dependency>
        <groupId>com.cyecize</groupId>
        <artifactId>summer</artifactId>
        <version>1.4</version>
    </dependency>
</dependencies>
```

---

## Quick Start (Embedded)

```java
@EnableWebSocket
public class MyApp extends DispatcherSolet {
    public static void main(String[] args) {
        JavacheEmbedded.startServer(8000, MyApp.class);
    }

    @RestController
    public static class HelloController {
        @GetMapping("/api/hello/{name}")
        public ResponseEntity<Map<String, String>> hello(@PathVariable("name") String name) {
            return ResponseEntity.ok(Map.of("greeting", "Hello, " + name + "!"));
        }
    }
}
```

---

## Documentation

- **[The Javache & Summer 1.4 Handbook (Учебник)](docs/handbook/README.md)** — Complete, chapter-by-chapter textbook walking through every module, the HTTP/1.1 pipeline, WebSockets, `ResourceAccessGuard`, Broccolina → Summer integration, `SecurityFilterChain`, Virtual Thread concurrency, 1.3 → 1.4 architectural diff, and Apache Tomcat comparison.
- **[Getting Started with Javache & Summer 1.4](docs/GETTING-STARTED-1.4.md)** — Quick setup guide for Embedded & Standalone, REST, Security 1.4, WebSockets, SPA hosting, `FileResponse`, MapStruct/Lombok, Async & Scheduling.
- **[Architecture & Data-Flow Diagrams](docs/ARCHITECTURE-1.4.md)** — Visual Mermaid diagrams of the module graph, request/WebSocket pipeline, Virtual Threads + `RequestContext` isolation, Magic-IoC 3.0 plugins, and HTTP/2 & Spring parity roadmaps.
- **[Migration Guide (1.3 → 1.4)](docs/MIGRATION-1.3-TO-1.4.md)** — Upgrading from local fat JARs (`1.3`) to the Maven repo (`1.3` drop-in or `1.4` Java 25 LTS).
- **[Security Audit & Hardening Report](docs/SECURITY-AUDIT-1.4.md)** — Detailed breakdown of all security fixes and production deployment checklist.
- **[Examples](Examples/readme.txt)** — Lean Java 25 Maven demos (Embedded REST/Security/WebSocket, Standalone `ROOT.jar`, Native SPA host).

---

## Building & Publishing From Source

Requires **JDK 25 LTS** (Maven `3.9.12` is bundled via `./mvnw`):

```bash
# Run full unit & integration test suite across all 11 modules
./mvnw clean test

# Build standalone distribution zip (src/javache-dist/target/javache-standard-1.4.zip)
./mvnw clean package

# Test and publish all 11 modules to https://mvn.cyecize.fun/releases (requires publish token in ~/.m2/settings.xml)
./scripts/deploy.sh
```
