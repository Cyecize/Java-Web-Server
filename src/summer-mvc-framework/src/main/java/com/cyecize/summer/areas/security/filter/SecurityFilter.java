package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

/**
 * Pluggable HTTP security filter participating in Summer's {@code SecurityFilterChain}
 * (e.g. JWT/opaque bearer token authentication, API keys, rate limiting, audit logging).
 */
@FunctionalInterface
public interface SecurityFilter {
    void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain) throws Exception;
}
