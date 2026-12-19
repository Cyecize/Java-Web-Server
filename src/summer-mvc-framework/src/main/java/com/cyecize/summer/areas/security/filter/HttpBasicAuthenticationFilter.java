package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.crypto.BCryptPasswordEncoder;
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

    // Constant-time timing-oracle dummy BCrypt hash when username does not exist
    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5E0tV0y6gZ5J1uT5o9Y1K4x7Z5Q2S";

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
                        if (user != null) {
                            if (this.passwordEncoder.matches(rawPassword, user.getPassword())) {
                                UserDetailsContextHolder.setUserDetails(user);
                            }
                        } else if (this.passwordEncoder instanceof BCryptPasswordEncoder) {
                            this.passwordEncoder.matches(rawPassword, DUMMY_BCRYPT_HASH);
                        }
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        chain.doFilter(request, response);
    }
}
