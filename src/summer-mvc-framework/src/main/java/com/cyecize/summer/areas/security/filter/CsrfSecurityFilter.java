package com.cyecize.summer.areas.security.filter;

import com.cyecize.http.HttpCookie;
import com.cyecize.http.HttpCookieImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.config.AntPathMatcher;
import com.cyecize.summer.areas.security.config.CsrfConfiguration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Double-submit cookie CSRF protection filter using constant-time token comparison.
 */
public class CsrfSecurityFilter implements SecurityFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final CsrfConfiguration config;
    private final List<Pattern> ignoredPatterns;

    public CsrfSecurityFilter(CsrfConfiguration config) {
        this.config = config;
        this.ignoredPatterns = config.getIgnoredPatterns().stream()
                .map(AntPathMatcher::compile)
                .toList();
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        if (this.config == null || !this.config.isEnabled()) {
            chain.doFilter(request, response);
            return;
        }

        final String normalizedPath = AntPathMatcher.normalizePath(request.getRelativeRequestURL());
        for (Pattern ignored : this.ignoredPatterns) {
            if (ignored.matcher(normalizedPath).matches()) {
                chain.doFilter(request, response);
                return;
            }
        }

        final HttpCookie existingCookie = request.getCookie(this.config.getCookieName());
        final String cookieToken = existingCookie != null ? existingCookie.getValue() : null;

        if (SAFE_METHODS.contains(request.getMethod().toUpperCase())) {
            if (cookieToken == null || cookieToken.isBlank()) {
                final String newToken = generateToken();
                final HttpCookieImpl cookie = new HttpCookieImpl(this.config.getCookieName(), newToken);
                cookie.setPath("/");
                cookie.setHttpOnly(false); // Readable by JS SPA clients for X-XSRF-TOKEN header
                cookie.setSecure(isHttpsProxyRequest(request));
                cookie.setSameSite("Lax");
                response.addCookie(cookie);
            }
            chain.doFilter(request, response);
            return;
        }

        String submittedToken = request.getHeader(this.config.getHeaderName());
        if (submittedToken == null || submittedToken.isBlank()) {
            submittedToken = request.getBodyParam(this.config.getParameterName());
        }

        if (cookieToken == null || cookieToken.isBlank()
                || submittedToken == null || submittedToken.isBlank()
                || !MessageDigest.isEqual(
                        cookieToken.getBytes(StandardCharsets.UTF_8),
                        submittedToken.getBytes(StandardCharsets.UTF_8))) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            response.addHeader("Content-Type", "text/plain; charset=UTF-8");
            response.setContent("Invalid or missing CSRF token.");
            return;
        }

        chain.doFilter(request, response);
    }

    private static String generateToken() {
        final byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean isHttpsProxyRequest(HttpSoletRequest request) {
        final String forwardedProto = request.getHeader("X-Forwarded-Proto");
        if (forwardedProto != null && !forwardedProto.isBlank()) {
            final int comma = forwardedProto.indexOf(',');
            final String first = (comma >= 0 ? forwardedProto.substring(0, comma) : forwardedProto).trim();
            return "https".equalsIgnoreCase(first);
        }
        return false;
    }
}
