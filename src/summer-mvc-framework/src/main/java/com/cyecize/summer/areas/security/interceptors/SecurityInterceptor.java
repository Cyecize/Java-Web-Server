package com.cyecize.summer.areas.security.interceptors;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.security.annotations.PreAuthorize;
import com.cyecize.summer.areas.security.config.SecurityFilterChain;
import com.cyecize.summer.areas.security.enums.AuthorizationType;
import com.cyecize.summer.areas.security.exceptions.NoSecurityConfigurationException;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.security.models.SecuredArea;
import com.cyecize.summer.areas.security.models.SecurityConfig;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.Optional;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.common.extensions.InterceptorAdapter;

import java.util.List;

@Component(lifespan = ServiceLifeSpan.REQUEST)
public class SecurityInterceptor implements InterceptorAdapter {

    private static final String NO_SECURITY_CONFIG_MSG = SecurityConfig.class.getName()
            + " or " + SecurityFilterChain.class.getName()
            + " configuration is missing, create one in a bean!";

    private final SecurityConfig securityConfig;

    private final SecurityFilterChain securityFilterChain;

    private final Principal principal;

    @Autowired
    public SecurityInterceptor(@Optional SecurityConfig securityConfig,
                               @Optional SecurityFilterChain securityFilterChain,
                               Principal principal) {
        this.securityConfig = securityConfig;
        this.securityFilterChain = securityFilterChain;
        this.principal = principal;
    }

    /**
     * Backwards-compatible constructor for tests and legacy code constructing SecurityInterceptor directly.
     */
    public SecurityInterceptor(SecurityConfig securityConfig, Principal principal) {
        this(securityConfig, null, principal);
    }

    @Override
    public boolean preHandle(HttpSoletRequest request, HttpSoletResponse response, Object handler) throws Exception {
        if (this.securityConfig != null) {
            if (request.getRelativeRequestURL().equals(this.securityConfig.getLogoutURL())) {
                this.securityConfig.getBeforeLogoutHandler().handle(request, response, this.securityConfig);
                this.principal.logout(request);
                this.securityConfig.getLogoutCompletedHandler().handle(request, response, this.securityConfig);
                return false;
            }

            if (!this.handleSecuredAreas(request, response)) {
                return false;
            }
        }

        if (!(handler instanceof ActionMethod actionMethod)) {
            return true;
        }

        PreAuthorize preAuthorize = actionMethod.getMethod().getAnnotation(PreAuthorize.class);
        if (preAuthorize != null) {
            return this.handleAnnotation(preAuthorize, request, response);
        }

        preAuthorize = actionMethod.getController().getServiceType().getAnnotation(PreAuthorize.class);
        if (preAuthorize != null) {
            return this.handleAnnotation(preAuthorize, request, response);
        }

        return true;
    }

    private boolean handleSecuredAreas(HttpSoletRequest request, HttpSoletResponse response) {
        final String normalizedUrl = normalizePath(request.getRelativeRequestURL());
        final List<SecuredArea> matchingAreas = this.securityConfig.getSecuredAreas().stream()
                .filter(sa -> sa.getRoute().matcher(normalizedUrl).matches())
                .toList();

        if (matchingAreas.isEmpty()) {
            return true;
        }

        if (!this.principal.isUserPresent()) {
            this.securityConfig.getNotLoggedInHandler().handle(request, response, this.securityConfig);
            return false;
        }

        for (SecuredArea securedArea : matchingAreas) {
            if (!this.principal.hasAuthority(securedArea.getAuthority())) {
                this.securityConfig.getNotPrivilegedHandler().handle(request, response, this.securityConfig);
                return false;
            }
        }

        return true;
    }

    private static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        String normalized = rawPath.replace('\\', '/').replaceAll("/{2,}", "/");
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        return normalized;
    }

    private boolean handleAnnotation(PreAuthorize annotation, HttpSoletRequest request, HttpSoletResponse response)
            throws Exception {
        if (this.securityConfig == null && this.securityFilterChain == null) {
            throw new NoSecurityConfigurationException(NO_SECURITY_CONFIG_MSG);
        }

        final boolean hasRoleConstraint = !annotation.role().isEmpty() || annotation.roles().length > 0;
        if (annotation.value() == AuthorizationType.ANY && !hasRoleConstraint) {
            return true;
        }

        if (annotation.value() == AuthorizationType.ANONYMOUS) {
            if (this.principal.isUserPresent()) {
                this.handleForbidden(request, response);
                return false;
            }
            return true;
        }

        if ((annotation.value() == AuthorizationType.LOGGED_IN || hasRoleConstraint) && !this.principal.isUserPresent()) {
            this.handleUnauthenticated(request, response);
            return false;
        }

        if (!annotation.role().isEmpty() && !this.principal.hasRole(annotation.role())) {
            this.handleForbidden(request, response);
            return false;
        }

        if (annotation.roles().length > 0 && !this.principal.hasAnyRole(annotation.roles())) {
            this.handleForbidden(request, response);
            return false;
        }

        return true;
    }

    private void handleUnauthenticated(HttpSoletRequest request, HttpSoletResponse response) throws Exception {
        if (this.securityFilterChain != null) {
            this.securityFilterChain.getAuthenticationEntryPoint().commence(request, response);
        } else {
            this.securityConfig.getNotLoggedInHandler().handle(request, response, this.securityConfig);
        }
    }

    private void handleForbidden(HttpSoletRequest request, HttpSoletResponse response) throws Exception {
        if (this.securityFilterChain != null) {
            this.securityFilterChain.getAccessDeniedHandler().handle(request, response);
        } else {
            this.securityConfig.getNotPrivilegedHandler().handle(request, response, this.securityConfig);
        }
    }

    @Override
    public int getOrder() {
        if (this.securityConfig != null) {
            return this.securityConfig.getSecurityInterceptorOrder();
        }
        return InterceptorAdapter.super.getOrder();
    }
}
