package com.cyecize.summer.areas.security.config;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

/**
 * Invoked when an unauthenticated client attempts to access a protected resource (typically 401 or redirect to login).
 */
@FunctionalInterface
public interface AuthenticationEntryPoint {
    void commence(HttpSoletRequest request, HttpSoletResponse response) throws Exception;
}
