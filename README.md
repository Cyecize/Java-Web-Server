# Javache Web Server & Summer MVC Framework (1.4 — Java 25 LTS)

A modular, pure-Java 25 HTTP/1.1 & WebSocket web server platform and Spring-inspired MVC framework — built from the ground up with zero servlet-container dependencies (no Tomcat, Netty, Jetty, or Undertow).

## What Is Java Web Server?

Java Web Server consists of multiple applications and APIs that are all custom-implemented, loosely mirroring the Apache Tomcat + Spring stack:

- **Apache Tomcat** → **Javache Web Server** (`javache`)
- **TomEE / Embedded Tomcat** → **Javache Embedded** (`javache-embedded`)
- **Catalina** → **Broccolina** (`broccolina`)
- **Coyote** → **Toyote** (`toyote`)
- **Spring MVC** → **Summer Framework** (`summer`)
- **Custom HTTP API** → **Javache HTTP API** (`http`)
- **Custom Servlet API** → **Solet API** (`solet`)
- **RFC 6455 WebSockets** → **Javache WebSocket** (`javache-websocket`)

### The Goal

Create a simplified but genuinely functional, production-capable web server platform—and by doing that, help me and visitors better understand how things such as IoC, HTTP, WebSockets, Security, and Resource handling work under the hood.

---

## Modules & Artifacts

| Component | Artifact (`com.cyecize:*`) | Role |
|---|---|---|
| **Javache HTTP API** | `http:1.4` | Case-insensitive HTTP/1.1 request/response models, RFC 6265 cookies, `HttpResponseWriter` SPI |
| **Javache Solet API** | `solet:1.4` | Servlet-like `HttpSolet`, `SoletOutputStream` (buffered & automatic chunked streaming) |
| **Javache Core API** | `javache-api:1.4` | `RequestHandler`, `ResourceAccessGuard`, `JavacheConfigValue`, `IoC` bridge |
| **Javache Web Server Core** | `javache:1.4` | Bounded Java 25 Virtual Threads TCP server, Keep-Alive loop, graceful shutdown |
| **Toyote** | `toyote:1.4` | Hardened HTTP/1.1 parser (chunked, multipart, anti-smuggling), static/SPA serving (`ETag`/`304`, `Range`/`206`, `gzip`) |
| **Broccolina** | `broccolina:1.4` | Webapp loader (`webapps/`), `SoletDispatcher`, hardened `HttpOnly`/`SameSite`/`Secure` sessions |
| **Javache WebSocket** | `javache-websocket:1.4` | Pure-Java RFC 6455 WebSocket engine on the main HTTP port with CSWSH Origin defense |
| **Javache Embedded** | `javache-embedded:1.4` | Embeddable server (`JavacheEmbedded.startServer` / `startServerAsync` with ephemeral port 0) |
| **Summer MVC** | `summer:1.4` | MVC + REST (`@RestController`, `ResponseEntity`), `SecurityFilterChain`, JTwig on Java 25, `FileResponse`, `@Enable*` plugins |
| **Standalone Dist** | `javache-dist:1.4` (`zip`) | Ready-to-run standalone server (`bin/`, `api/`, `lib/`, `config/`, `webapps/`, `StartJavache.sh`/`.bat`) |

### Main Functionalities

- Similar to Tomcat, standalone Javache can drop applications into a `webapps` folder (configurable), extract them, and run them in isolated classloaders.
- Extensible via pluggable `RequestHandler` modules (Toyote, WebSocket, Broccolina, or your own custom handlers placed in `lib/` or `api/`).
- **Summer MVC** is a fully custom MVC & REST framework with templating (JTwig), dependency injection, path variables, binding models, validation, `SecurityFilterChain` + `@PreAuthorize`, interceptors, custom data adapters, native WebSockets, `@Async`, `@Scheduled`, MapStruct support, and multipart file uploads/downloads.

### Embedded Web Server

**Javache Embedded** is an embeddable version of Javache Web Server that provides better debugging and much faster build times while developing—and is also ready for production deployments (e.g., fat JAR / Docker containers).

Another benefit of the embedded server is that it can be used to create desktop applications with HTML, CSS, and JavaScript. For example, you can bundle an embedded browser (such as CEF) in the same application browsing `localhost`, while Javache acts as a normal web server returning views or JSON data—a great approach for building desktop apps if you are more comfortable with HTML/JS than JavaFX or Swing.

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

### Running Standalone (`webapps/`)

1. Build the standalone distribution with `./mvnw clean package` and extract `src/javache-dist/target/javache-standard-1.4.zip`.
2. Place your application `.jar` inside the `webapps/` directory (name it `ROOT.jar` to serve at `/`, or `myapp.jar` to serve at `/myapp`).
   Your standalone webapp `.jar` should be structured like so:
   - **`classes/`** — compiled classes and resources
   - **`lib/`** — application `.jar` dependencies (or place shared libraries in Javache's `lib/` folder)
3. Run **`StartJavache.sh`** (Linux/macOS) or **`StartJavache.bat`** (Windows) to start the server (default port `8000`).

See the `Examples/` directory for ready-to-run embedded, standalone `ROOT.jar`, and native SPA hosting examples.

---

## Documentation

- **[The Javache & Summer 1.4 Handbook (Учебник)](docs/handbook/README.md)** — Complete, chapter-by-chapter textbook walking through every module, the HTTP/1.1 pipeline, WebSockets, `ResourceAccessGuard`, Broccolina → Summer integration, `SecurityFilterChain`, Virtual Thread concurrency, 1.3 → 1.4 architectural diff, and Apache Tomcat comparison.
- **[Getting Started with Javache & Summer 1.4](docs/GETTING-STARTED-1.4.md)** — Quick setup guide for Embedded & Standalone, REST, Security 1.4, WebSockets, SPA hosting, `FileResponse`, MapStruct/Lombok, Async & Scheduling.
- **[Architecture & Data-Flow Diagrams](docs/ARCHITECTURE-1.4.md)** — Visual Mermaid diagrams of the module graph, request/WebSocket pipeline, Virtual Threads + `RequestContext` isolation, Magic-IoC 3.0 plugins, and HTTP/2 & Spring parity roadmaps.
- **[Migration Guide (1.3 → 1.4)](docs/MIGRATION-1.3-TO-1.4.md)** — Upgrading from local fat JARs (`1.3`) to the Maven repo (`1.3` drop-in or `1.4` Java 25 LTS).
- **[Security Audit & Hardening Report](docs/SECURITY-AUDIT-1.4.md)** — Detailed breakdown of all security fixes and production deployment checklist.
- **[Examples](Examples/readme.txt)** — Lean Java 25 Maven demos (Embedded REST/Security/WebSocket, Standalone `ROOT.jar`, Native SPA host).

---

## Technologies Used

- **Java 25 LTS** (Virtual Threads, modern standard library)
- **Maven** (`./mvnw` wrapper included)
- **[Magic-IoC-Container](https://github.com/Cyecize/Magic-IoC-Container)** (`com.cyecize:ioc:3.0`) — Independent Dependency Injection & AOP container library used by Javache since version 1.3 (powered by ByteBuddy & Objenesis in 3.0). I have the code in my profile and a video on my YouTube channel demonstrating how to build one.
- **nio-multipart-parser** — used in Toyote for parsing multipart requests
- **Jackson Databind** — used in Summer MVC for JSON serialization/deserialization (Gson in older versions)
- **Apache Tika** — used in Toyote for detecting media types
- **JTwig (`org.jtwig`)** — used as the default templating engine in Summer MVC (patched for Java 25 LTS)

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

---

## More Info

- If you are having trouble running the app, contact me at **ceci2205@abv.bg**.
- Check out **[White-Goods-Backend-Javache](https://github.com/Cyecize/White-Goods-Backend-Javache)** — a real production REST application built on this framework demonstrating REST and web development best practices.

---

## Credits

The idea for this project came from a workshop in a software academy that I went to.

The web server that we made there was intended to show really vaguely the idea behind web servers and how they operate. We had about 5 labs and the final app was really buggy and slow, and it lacked many functionalities that are essential, such as asynchronous requests, uploading files, dependency injection, template engine, exception handling, security, interceptors, an embedded version of the server, and basically the whole app was really primitive.

So I decided to start from the ground up and create a somewhat similar application, but more functional—which resulted in something totally different from the original project except the names of the mini applications such as Summer, Javache, and so on.
