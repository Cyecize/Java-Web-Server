package com.cyecize.summer.areas.security.models;

import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpSessionImpl;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.constants.SecurityConstants;

import java.util.ArrayList;
import java.util.Collection;

@Component
public class Principal {

    public Principal() {
    }

    public UserDetails getUser() {
        return UserDetailsContextHolder.getUserDetails();
    }

    public void setUser(UserDetails user) {
        UserDetailsContextHolder.setUserDetails(user);
        markContextUserModified();
    }

    /**
     * Authenticates {@code user} and rotates the {@link HttpSession} ID to prevent Session Fixation.
     */
    public void login(UserDetails user, HttpSoletRequest request) {
        UserDetailsContextHolder.setUserDetails(user);
        markContextUserModified();
        if (request != null) {
            final HttpSession oldSession = request.getSession();
            if (oldSession != null) {
                oldSession.invalidate();
            }
            final HttpSession newSession = new HttpSessionImpl();
            newSession.addAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY, user);
            request.setSession(newSession);
        }
    }

    public void logout() {
        this.setUser(null);
    }

    /**
     * Logs out the current user and invalidates the {@link HttpSession} (causing Broccolina to
     * expire the {@code JAVACHE_SESSION_ID} cookie).
     */
    public void logout(HttpSoletRequest request) {
        UserDetailsContextHolder.clear();
        markContextUserModified();
        if (request != null && request.getSession() != null) {
            request.getSession().invalidate();
        }
    }

    private static void markContextUserModified() {
        final RequestContext ctx = RequestContextHolder.getContext();
        if (ctx != null) {
            ctx.markUserDetailsModified();
        }
    }

    public boolean isUserPresent() {
        return this.getUser() != null;
    }

    public boolean hasAuthority(String authority) {
        if (!this.isUserPresent() || authority == null || authority.isEmpty() || this.getUser().getAuthorities() == null) {
            return false;
        }

        return this.getUser().getAuthorities()
                .stream()
                .anyMatch(a -> a != null && authority.equals(a.getAuthority()));
    }

    /**
     * Checks whether the user holds the given role, accepting both exact matches and
     * {@code ROLE_}-prefixed conventions (e.g., {@code hasRole("ADMIN")} matches {@code "ADMIN"} or {@code "ROLE_ADMIN"}).
     */
    public boolean hasRole(String role) {
        if (role == null || role.isEmpty()) {
            return false;
        }
        if (this.hasAuthority(role)) {
            return true;
        }
        if (role.startsWith("ROLE_")) {
            return this.hasAuthority(role.substring("ROLE_".length()));
        }
        return this.hasAuthority("ROLE_" + role);
    }

    public boolean hasAnyRole(String... roles) {
        if (roles == null || roles.length == 0) {
            return false;
        }
        for (String role : roles) {
            if (this.hasRole(role)) {
                return true;
            }
        }
        return false;
    }

    public Collection<GrantedAuthority> getAuthorities() {
        return this.isUserPresent() && this.getUser().getAuthorities() != null
                ? this.getUser().getAuthorities()
                : new ArrayList<>();
    }
}
