package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.config.SecurityHeadersConfiguration;

public class SecurityHeadersFilter implements SecurityFilter {

    private final SecurityHeadersConfiguration config;

    public SecurityHeadersFilter(SecurityHeadersConfiguration config) {
        this.config = config;
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        if (this.config != null && this.config.isEnabled()) {
            if (this.config.isContentTypeOptionsNosniff() && response.getHeader("X-Content-Type-Options") == null) {
                response.addHeader("X-Content-Type-Options", "nosniff");
            }
            if (this.config.getFrameOptions() != null && response.getHeader("X-Frame-Options") == null) {
                response.addHeader("X-Frame-Options", this.config.getFrameOptions());
            }
            if (this.config.getReferrerPolicy() != null && response.getHeader("Referrer-Policy") == null) {
                response.addHeader("Referrer-Policy", this.config.getReferrerPolicy());
            }
            if (this.config.getHstsHeader() != null && response.getHeader("Strict-Transport-Security") == null) {
                response.addHeader("Strict-Transport-Security", this.config.getHstsHeader());
            }
        }
        chain.doFilter(request, response);
    }
}
