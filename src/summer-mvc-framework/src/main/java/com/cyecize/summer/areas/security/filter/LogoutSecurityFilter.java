package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.config.AntPathMatcher;
import com.cyecize.summer.areas.security.config.LogoutConfiguration;
import com.cyecize.summer.areas.security.models.Principal;

public class LogoutSecurityFilter implements SecurityFilter {

    private final LogoutConfiguration config;
    private final Principal principal;

    public LogoutSecurityFilter(LogoutConfiguration config, Principal principal) {
        this.config = config;
        this.principal = principal;
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        if (this.config != null && this.config.isEnabled()) {
            final String path = AntPathMatcher.normalizePath(request.getRelativeRequestURL());
            final String targetPath = AntPathMatcher.normalizePath(this.config.getLogoutUrl());
            final boolean methodMatches = this.config.getHttpMethod() == null
                    || this.config.getHttpMethod().name().equalsIgnoreCase(request.getMethod());

            if (methodMatches && path.equals(targetPath)) {
                if (this.config.isInvalidateSession()) {
                    this.principal.logout(request);
                } else {
                    this.principal.logout();
                }
                final String redirectUrl = this.config.getLogoutSuccessUrl();
                if (redirectUrl != null && !redirectUrl.isBlank()) {
                    final String ctx = request.getContextPath() != null ? request.getContextPath() : "";
                    response.sendRedirect(redirectUrl.startsWith("http") ? redirectUrl : (ctx + redirectUrl));
                }
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
