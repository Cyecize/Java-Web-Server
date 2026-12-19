package com.cyecize.summer.common.models;

import com.cyecize.http.HttpStatus;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Strongly-typed HTTP response wrapper carrying status code, headers, and an optional body.
 * Inspired by Spring's {@code ResponseEntity<T>}.
 */
public class ResponseEntity<T> {

    private final HttpStatus status;

    private final Map<String, String> headers;

    private final T body;

    public ResponseEntity(HttpStatus status) {
        this(null, Collections.emptyMap(), status);
    }

    public ResponseEntity(T body, HttpStatus status) {
        this(body, Collections.emptyMap(), status);
    }

    public ResponseEntity(T body, Map<String, String> headers, HttpStatus status) {
        this.status = Objects.requireNonNullElse(status, HttpStatus.OK);
        this.headers = headers != null ? new LinkedHashMap<>(headers) : new LinkedHashMap<>();
        this.body = body;
    }

    public HttpStatus getStatus() {
        return this.status;
    }

    public int getStatusCodeValue() {
        return this.status.getStatusCode();
    }

    public Map<String, String> getHeaders() {
        return Collections.unmodifiableMap(this.headers);
    }

    public T getBody() {
        return this.body;
    }

    public boolean hasBody() {
        return this.body != null;
    }

    public static <T> ResponseEntity<T> ok(T body) {
        return new ResponseEntity<>(body, HttpStatus.OK);
    }

    public static BodyBuilder ok() {
        return status(HttpStatus.OK);
    }

    public static <T> ResponseEntity<T> created(String location, T body) {
        return status(HttpStatus.CREATED).header("Location", location).body(body);
    }

    public static BodyBuilder created(String location) {
        return status(HttpStatus.CREATED).header("Location", location);
    }

    public static BodyBuilder accepted() {
        return status(HttpStatus.ACCEPTED);
    }

    public static ResponseEntity<Void> noContent() {
        return new ResponseEntity<>(HttpStatus.NO_CONTENT);
    }

    public static BodyBuilder badRequest() {
        return status(HttpStatus.BAD_REQUEST);
    }

    public static ResponseEntity<Void> notFound() {
        return new ResponseEntity<>(HttpStatus.NOT_FOUND);
    }

    public static BodyBuilder status(HttpStatus status) {
        return new BodyBuilder(status);
    }

    public static BodyBuilder status(int statusCode) {
        for (HttpStatus s : HttpStatus.values()) {
            if (s.getStatusCode() == statusCode) {
                return new BodyBuilder(s);
            }
        }
        throw new IllegalArgumentException("Unsupported HttpStatus code: " + statusCode);
    }

    public static final class BodyBuilder {
        private final HttpStatus status;
        private final Map<String, String> headers = new LinkedHashMap<>();

        private BodyBuilder(HttpStatus status) {
            this.status = Objects.requireNonNullElse(status, HttpStatus.OK);
        }

        public BodyBuilder header(String name, String value) {
            this.headers.put(name, value);
            return this;
        }

        public BodyBuilder headers(Map<String, String> extraHeaders) {
            if (extraHeaders != null) {
                this.headers.putAll(extraHeaders);
            }
            return this;
        }

        public BodyBuilder contentType(String contentType) {
            this.headers.put("Content-Type", contentType);
            return this;
        }

        public <T> ResponseEntity<T> body(T body) {
            return new ResponseEntity<>(body, this.headers, this.status);
        }

        public ResponseEntity<Void> build() {
            return new ResponseEntity<>(null, this.headers, this.status);
        }
    }
}
