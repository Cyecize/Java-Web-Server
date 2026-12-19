package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.crypto.PasswordEncoder;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.interfaces.UserDetailsService;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * RFC 7617 HTTP Basic authentication filter verifying credentials against
 * {@link UserDetailsService} and {@link PasswordEncoder}.
 */
public class HttpBasicAuthenticationFilter implements SecurityFilter {

    private final UserDetailsService userDetailsService;
    private final PasswordEncoder passwordEncoder;

    public HttpBasicAuthenticationFilter(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        if (UserDetailsContextHolder.getUserDetails() == null) {
            final String authHeader = request.getHeader("Authorization");
            if (authHeader != null && authHeader.regionMatches(true, 0, "Basic ", 0, 6)) {
                try {
                    final String encoded = authHeader.substring(6).trim();
                    final String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
                    final int colon = decoded.indexOf(':');
                    if (colon > 0) {
                        final String username = decoded.substring(0, colon);
                        final String rawPassword = decoded.substring(colon + 1);
                        final UserDetails user = this.userDetailsService.loadUserByUsername(username);
                        if (user != null && this.passwordEncoder.matches(rawPassword, user.getPassword())) {
                            UserDetailsContextHolder.setUserDetails(user);
                        }
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        chain.doFilter(request, response);
    }
}
