package com.cyecize.summer.areas.security;

import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequestImpl;
import com.cyecize.solet.HttpSoletResponseImpl;
import com.cyecize.summer.areas.security.interceptors.SecurityInterceptor;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.security.models.SecuredArea;
import com.cyecize.summer.areas.security.models.SecurityConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SecurityInterceptorFailClosedTest {

    @AfterEach
    void clearContext() {
        UserDetailsContextHolder.setUserDetails(null);
    }

    private static HttpSoletRequestImpl soletReq(String url) {
        HttpRequestImpl raw = new HttpRequestImpl();
        raw.setRequestURL(url);
        HttpSoletRequestImpl soletReq = new HttpSoletRequestImpl(raw);
        soletReq.setContextPath("");
        return soletReq;
    }

    private static UserDetails userWithRoles(String... roles) {
        List<GrantedAuthority> authorities = java.util.Arrays.stream(roles)
                .map(r -> (GrantedAuthority) () -> r)
                .toList();
        return new UserDetails() {
            @Override public String getUsername() { return "alice"; }
            @Override public String getPassword() { return "pw"; }
            @Override public Collection<GrantedAuthority> getAuthorities() { return authorities; }
        };
    }

    @Test
    void nonThrowingNotPrivilegedHandlerFailsClosedAndDoubleSlashCannotBypass() throws Exception {
        AtomicBoolean handlerCalled = new AtomicBoolean(false);
        SecurityConfig cfg = new SecurityConfig()
                .addSecuredArea(new SecuredArea("/admin", "ROLE_USER"))
                .addSecuredArea(new SecuredArea("/admin/super", "ROLE_SUPER"))
                .setNotPrivilegedHandler((req, res, c) -> {
                    handlerCalled.set(true);
                    res.setStatusCode(HttpStatus.FORBIDDEN);
                });

        Principal principal = new Principal();
        principal.setUser(userWithRoles("ROLE_USER"));
        SecurityInterceptor interceptor = new SecurityInterceptor(cfg, principal);

        HttpSoletResponseImpl res = new HttpSoletResponseImpl(new HttpResponseImpl(), new ByteArrayOutputStream());

        // User has ROLE_USER but NOT ROLE_SUPER -> must evaluate ALL matching areas and return false!
        boolean allowed = interceptor.preHandle(soletReq("/admin/super/panel"), res, new Object());
        assertFalse(allowed, "SecurityInterceptor must return false (fail-closed) when user lacks authority");
        assertTrue(handlerCalled.get());
        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());

        // Double-slash bypass attempt //admin/super/panel must ALSO be blocked!
        handlerCalled.set(false);
        assertFalse(interceptor.preHandle(soletReq("//admin/super/panel"), res, new Object()),
                "Double-slash path must not bypass SecuredArea");
        assertTrue(handlerCalled.get());

        // Case variation /ADMIN/SUPER/panel must ALSO be blocked!
        handlerCalled.set(false);
        assertFalse(interceptor.preHandle(soletReq("/ADMIN/SUPER/panel"), res, new Object()));
        assertTrue(handlerCalled.get());

        // Unrelated sibling prefix /administration must NOT be falsely blocked by /admin
        assertTrue(interceptor.preHandle(soletReq("/administration/info"), res, new Object()));
    }
}
