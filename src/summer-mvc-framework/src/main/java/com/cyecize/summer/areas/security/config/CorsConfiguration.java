package com.cyecize.summer.areas.security.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * First-class CORS policy configuration for {@link HttpSecurity}.
 */
public class CorsConfiguration {

    private final List<String> allowedOrigins = new ArrayList<>();
    private final List<String> allowedMethods = new ArrayList<>(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    private final List<String> allowedHeaders = new ArrayList<>(List.of("Authorization", "Content-Type", "X-XSRF-TOKEN", "X-Requested-With"));
    private final List<String> exposedHeaders = new ArrayList<>();
    private boolean allowCredentials = false;
    private long maxAgeSeconds = 3600L;

    public CorsConfiguration allowedOrigins(String... origins) {
        this.allowedOrigins.clear();
        if (origins != null) {
            this.allowedOrigins.addAll(Arrays.asList(origins));
        }
        return this;
    }

    public CorsConfiguration allowedMethods(String... methods) {
        this.allowedMethods.clear();
        if (methods != null) {
            this.allowedMethods.addAll(Arrays.asList(methods));
        }
        return this;
    }

    public CorsConfiguration allowedHeaders(String... headers) {
        this.allowedHeaders.clear();
        if (headers != null) {
            this.allowedHeaders.addAll(Arrays.asList(headers));
        }
        return this;
    }

    public CorsConfiguration exposedHeaders(String... headers) {
        this.exposedHeaders.clear();
        if (headers != null) {
            this.exposedHeaders.addAll(Arrays.asList(headers));
        }
        return this;
    }

    public CorsConfiguration allowCredentials(boolean allowCredentials) {
        this.allowCredentials = allowCredentials;
        return this;
    }

    public CorsConfiguration maxAge(long maxAgeSeconds) {
        this.maxAgeSeconds = maxAgeSeconds;
        return this;
    }

    public List<String> getAllowedOrigins() {
        return Collections.unmodifiableList(this.allowedOrigins);
    }

    public List<String> getAllowedMethods() {
        return Collections.unmodifiableList(this.allowedMethods);
    }

    public List<String> getAllowedHeaders() {
        return Collections.unmodifiableList(this.allowedHeaders);
    }

    public List<String> getExposedHeaders() {
        return Collections.unmodifiableList(this.exposedHeaders);
    }

    public boolean isAllowCredentials() {
        return this.allowCredentials;
    }

    /**
     * Prevents the classic CORS credential-theft misconfiguration where wildcard {@code "*"}
     * is combined with {@code allowCredentials(true)}.
     */
    public void validate() {
        if (this.allowCredentials && this.allowedOrigins.contains("*")) {
            throw new IllegalArgumentException(
                    "Invalid CORS configuration: allowedOrigins(\"*\") cannot be combined with allowCredentials(true). "
                            + "List explicit trusted origins instead."
            );
        }
    }

    public long getMaxAgeSeconds() {
        return this.maxAgeSeconds;
    }

    public boolean isOriginAllowed(String origin) {
        if (origin == null || origin.isBlank()) {
            return false;
        }
        for (String allowed : this.allowedOrigins) {
            if ("*".equals(allowed) || allowed.equalsIgnoreCase(origin.trim())) {
                return true;
            }
        }
        return false;
    }
}
