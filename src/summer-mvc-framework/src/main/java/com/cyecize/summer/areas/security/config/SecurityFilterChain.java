package com.cyecize.summer.areas.security.config;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.filter.SecurityFilter;
import com.cyecize.summer.areas.security.filter.SecurityFilterChainContext;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Immutable ordered chain of {@link SecurityFilter}s produced by {@link HttpSecurity#build()}.
 */
public class SecurityFilterChain {

    private final List<SecurityFilter> filters;
    private final SessionCreationPolicy sessionCreationPolicy;
    private final AuthenticationEntryPoint authenticationEntryPoint;
    private final AccessDeniedHandler accessDeniedHandler;

    public SecurityFilterChain(List<SecurityFilter> filters,
                               SessionCreationPolicy sessionCreationPolicy,
                               AuthenticationEntryPoint authenticationEntryPoint,
                               AccessDeniedHandler accessDeniedHandler) {
        this.filters = Collections.unmodifiableList(filters);
        this.sessionCreationPolicy = sessionCreationPolicy != null ? sessionCreationPolicy : SessionCreationPolicy.IF_REQUIRED;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    public SessionCreationPolicy getSessionCreationPolicy() {
        return this.sessionCreationPolicy;
    }

    public boolean isStateless() {
        return this.sessionCreationPolicy == SessionCreationPolicy.STATELESS;
    }

    public AuthenticationEntryPoint getAuthenticationEntryPoint() {
        return this.authenticationEntryPoint;
    }

    public AccessDeniedHandler getAccessDeniedHandler() {
        return this.accessDeniedHandler;
    }

    public List<SecurityFilter> getFilters() {
        return this.filters;
    }

    /**
     * Executes all security filters in order, invoking {@code terminalHandler} only if every
     * filter calls {@code chain.doFilter(...)}.
     *
     * @return {@code true} if the terminal handler was reached (request allowed);
     *         {@code false} if a filter short-circuited the chain (e.g., 401/403/CORS preflight/logout).
     */
    public boolean execute(HttpSoletRequest request,
                           HttpSoletResponse response,
                           SecurityFilterChainContext terminalHandler) throws Exception {
        final AtomicBoolean reachedEnd = new AtomicBoolean(false);
        this.invokeAt(0, request, response, (req, res) -> {
            reachedEnd.set(true);
            if (terminalHandler != null) {
                terminalHandler.doFilter(req, res);
            }
        });
        return reachedEnd.get();
    }

    private void invokeAt(int index,
                          HttpSoletRequest request,
                          HttpSoletResponse response,
                          SecurityFilterChainContext terminal) throws Exception {
        if (index >= this.filters.size()) {
            terminal.doFilter(request, response);
            return;
        }
        final SecurityFilter current = this.filters.get(index);
        current.doFilter(request, response, (req, res) -> this.invokeAt(index + 1, req, res, terminal));
    }
}
