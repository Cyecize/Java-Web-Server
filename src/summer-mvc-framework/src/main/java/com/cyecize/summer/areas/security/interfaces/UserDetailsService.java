package com.cyecize.summer.areas.security.interfaces;

@FunctionalInterface
public interface UserDetailsService {

    /**
     * Loads user details by username, or returns {@code null} if no matching user exists.
     */
    UserDetails loadUserByUsername(String username);
}
