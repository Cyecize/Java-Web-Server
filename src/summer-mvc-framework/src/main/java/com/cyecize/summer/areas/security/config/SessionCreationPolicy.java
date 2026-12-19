package com.cyecize.summer.areas.security.config;

public enum SessionCreationPolicy {
    /**
     * Stateful mode: loads and persists {@code UserDetails} in {@code HttpSession} when needed.
     */
    IF_REQUIRED,

    /**
     * Stateless API mode: never reads or writes {@code HttpSession} and never emits
     * {@code Set-Cookie: JAVACHE_SESSION_ID}.
     */
    STATELESS
}
