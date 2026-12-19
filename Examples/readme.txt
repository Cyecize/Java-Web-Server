Javache & Summer 1.4 Examples (Java 25 LTS)
===========================================

All examples are lean Maven projects (zero bundled JARs) that pull Javache,
Summer, and Magic-IoC directly from https://mvn.cyecize.fun/releases.

1. 01-Embedded-Summer-REST-Security-WebSocket-1.4.zip
   Full embedded Javache 1.4 + Summer MVC 1.4 application demonstrating:
   - @RestController & ResponseEntity<T>
   - SecurityFilterChain + HttpSecurity + BCryptPasswordEncoder + @AuthenticationPrincipal
   - Native RFC 6455 WebSockets (@EnableWebSocket + WebSocketConfigurer)
   - JTwig rendering on Java 25 LTS
   - Ready-to-build multi-stage Java 25 Dockerfile
   Build & run:
     mvn clean package && java -jar target/javache-embedded-demo-1.4.0.jar

2. 02-Standalone-Webapp-1.4.zip
   Minimal standalone Javache 1.4 webapp (Solet API + static index.html)
   packaged as target/ROOT.jar for deployment into javache-standard-1.4.zip's
   webapps/ directory.
   Build:
     mvn clean package
   Deploy:
     Copy target/ROOT.jar into <javache-standard-1.4>/webapps/ and run ./StartJavache.sh

3. 03-Native-SPA-Hosting-1.4.zip
   Zero-hack Angular/React/Vue SPA static host using Toyote 1.4's native
   SPA_ENABLED, SPA_INDEX_FILE, SPA_EXCLUDE_PREFIXES, STATIC_RESOURCE_DIRS,
   ETag/304, Range/206, and gzip compression.
   Build & run:
     mvn clean package && java -jar target/javache-spa-server-1.4.0.jar
