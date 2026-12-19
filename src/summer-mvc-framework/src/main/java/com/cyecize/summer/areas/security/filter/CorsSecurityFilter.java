package com.cyecize.summer.areas.security.filter;

import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.config.CorsConfiguration;

public class CorsSecurityFilter implements SecurityFilter {

    private final CorsConfiguration corsConfig;

    public CorsSecurityFilter(CorsConfiguration corsConfig) {
        if (corsConfig != null) {
            corsConfig.validate();
        }
        this.corsConfig = corsConfig;
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        final String origin = request.getHeader("Origin");
        if (this.corsConfig != null && origin != null && !origin.isBlank()) {
            if (this.corsConfig.isOriginAllowed(origin)) {
                final boolean wildcardOnly = !this.corsConfig.isAllowCredentials()
                        && this.corsConfig.getAllowedOrigins().size() == 1
                        && "*".equals(this.corsConfig.getAllowedOrigins().get(0));

                response.addHeader("Access-Control-Allow-Origin", wildcardOnly ? "*" : origin.trim());
                response.addHeader("Vary", "Origin");
                if (this.corsConfig.isAllowCredentials()) {
                    response.addHeader("Access-Control-Allow-Credentials", "true");
                }
                if (!this.corsConfig.getExposedHeaders().isEmpty()) {
                    response.addHeader("Access-Control-Expose-Headers", String.join(", ", this.corsConfig.getExposedHeaders()));
                }

                // Handle CORS preflight immediately without requiring controller OPTIONS mapping
                if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                        && request.getHeader("Access-Control-Request-Method") != null) {
                    response.addHeader("Access-Control-Allow-Methods", String.join(", ", this.corsConfig.getAllowedMethods()));
                    final String reqHeaders = request.getHeader("Access-Control-Request-Headers");
                    if (this.corsConfig.getAllowedHeaders().contains("*") && reqHeaders != null) {
                        response.addHeader("Access-Control-Allow-Headers", reqHeaders);
                    } else if (!this.corsConfig.getAllowedHeaders().isEmpty()) {
                        response.addHeader("Access-Control-Allow-Headers", String.join(", ", this.corsConfig.getAllowedHeaders()));
                    }
                    response.addHeader("Access-Control-Max-Age", String.valueOf(this.corsConfig.getMaxAgeSeconds()));
                    response.setStatusCode(HttpStatus.NO_CONTENT);
                    response.setContent(new byte[0]);
                    return;
                }
            } else if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                    && request.getHeader("Access-Control-Request-Method") != null) {
                response.setStatusCode(HttpStatus.FORBIDDEN);
                response.setContent("CORS origin not allowed");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
