package com.cyecize.summer.areas.security.config;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

/**
 * Invoked when an authenticated client lacks the required role/authority for a resource (typically 403 Forbidden).
 */
@FunctionalInterface
public interface AccessDeniedHandler {
    void handle(HttpSoletRequest request, HttpSoletResponse response) throws Exception;
}
