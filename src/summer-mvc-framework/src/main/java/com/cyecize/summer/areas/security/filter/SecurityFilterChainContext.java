package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

@FunctionalInterface
public interface SecurityFilterChainContext {
    void doFilter(HttpSoletRequest request, HttpSoletResponse response) throws Exception;
}
