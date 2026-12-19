package com.cyecize.summer.areas.security;

import com.cyecize.http.HttpCookie;
import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpSessionStorage;
import com.cyecize.http.HttpStatus;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.ResourceAccessGuard;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletRequestImpl;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.HttpSoletResponseImpl;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.summer.areas.security.config.SecurityFilterChain;
import com.cyecize.summer.areas.security.exceptions.UnauthorizedException;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.SecuredArea;
import com.cyecize.summer.areas.security.models.SecurityConfig;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.constants.SecurityConstants;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Bridges Summer's security ({@link SecurityFilterChain} and/or legacy {@link SecurityConfig})
 * into Toyote's {@link ResourceAccessGuard} SPI.
 * <p>
 * Guarantees that static files and SPA fallbacks are ALWAYS protected regardless of
 * {@code TOYOTE_RESOURCE_HANDLER_ORDER} vs {@code BROCCOLINA_SOLET_DISPATCHER_ORDER}.
 */
public class SummerResourceAccessGuard implements ResourceAccessGuard {

    private static final String SESSION_COOKIE_NAME = "JAVACHE_SESSION_ID";

    private final SoletConfig soletConfig;

    private final SecurityFilterChain securityFilterChain;

    private final SecurityConfig securityConfig;

    private final String contextPath;

    public SummerResourceAccessGuard(SoletConfig soletConfig, SecurityConfig securityConfig) {
        this(soletConfig, null, securityConfig);
    }

    public SummerResourceAccessGuard(SoletConfig soletConfig,
                                     SecurityFilterChain securityFilterChain,
                                     SecurityConfig securityConfig) {
        this.soletConfig = soletConfig;
        this.securityFilterChain = securityFilterChain;
        this.securityConfig = securityConfig;
        final Object prefixAttr = soletConfig != null
                ? soletConfig.getAttribute(SoletConstants.SOLET_CONFIG_APP_NAME_PREFIX)
                : null;
        this.contextPath = prefixAttr != null ? prefixAttr.toString() : "";
    }

    @Override
    public boolean canAccess(Object rawRequest,
                             Object rawResponse,
                             OutputStream outputStream,
                             RequestHandlerSharedData sharedData) throws IOException {
        if ((this.securityFilterChain == null && this.securityConfig == null)
                || !(rawRequest instanceof HttpRequest request)
                || !(rawResponse instanceof HttpResponse response)) {
            return true;
        }

        final String requestUrl = request.getRequestURL();
        if (requestUrl == null) {
            return true;
        }

        if (!this.contextPath.isEmpty()
                && !requestUrl.equals(this.contextPath)
                && !requestUrl.startsWith(this.contextPath + "/")) {
            return true;
        }

        final HttpSoletRequest soletRequest = new HttpSoletRequestImpl(request);
        soletRequest.setContextPath(this.contextPath);
        final HttpSoletResponse soletResponse = new HttpSoletResponseImpl(response, outputStream, request);

        if (this.securityFilterChain != null) {
            final boolean allowed = this.checkFilterChain(request, soletRequest, soletResponse);
            if (!allowed) {
                return false;
            }
        }

        if (this.securityConfig != null) {
            return this.checkLegacySecurityConfig(request, soletRequest, soletResponse);
        }

        return true;
    }

    private boolean checkFilterChain(HttpRequest request, HttpSoletRequest soletRequest, HttpSoletResponse soletResponse)
            throws IOException {
        RequestContextHolder.setContext(new RequestContext(soletRequest, soletResponse));
        try {
            if (!this.securityFilterChain.isStateless()) {
                final HttpSession session = this.resolveExistingSession(request);
                if (session != null) {
                    soletRequest.setSession(session);
                    final UserDetails user = (UserDetails) session.getAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY);
                    UserDetailsContextHolder.setUserDetails(user);
                }
            }

            final boolean allowed = this.securityFilterChain.execute(soletRequest, soletResponse, null);
            if (!allowed) {
                if (!soletResponse.getOutputStream().isDirty()) {
                    if (soletResponse.getStatusCode() == null) {
                        soletResponse.setStatusCode(HttpStatus.FORBIDDEN);
                    }
                    soletResponse.getOutputStream().write();
                }
                return false;
            }
            return true;
        } catch (UnauthorizedException ex) {
            soletResponse.setStatusCode(HttpStatus.UNAUTHORIZED);
            soletResponse.addHeader("Content-Type", "text/plain; charset=UTF-8");
            soletResponse.setContent(ex.getMessage() != null ? ex.getMessage() : "401 Unauthorized");
            soletResponse.getOutputStream().write();
            return false;
        } catch (Exception ex) {
            throw new IOException("SecurityFilterChain failed during static resource check.", ex);
        } finally {
            RequestContextHolder.clear();
        }
    }

    private boolean checkLegacySecurityConfig(HttpRequest request,
                                              HttpSoletRequest soletRequest,
                                              HttpSoletResponse soletResponse) throws IOException {
        final String normalizedUrl = normalizePath(soletRequest.getRelativeRequestURL());
        final List<SecuredArea> matchingAreas = this.securityConfig.getSecuredAreas().stream()
                .filter(sa -> sa.getRoute().matcher(normalizedUrl).matches())
                .toList();

        if (matchingAreas.isEmpty()) {
            return true;
        }

        final HttpSession session = this.resolveExistingSession(request);
        final UserDetails user = session != null
                ? (UserDetails) session.getAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY)
                : null;
        if (session != null) {
            soletRequest.setSession(session);
        }

        if (user == null) {
            this.handleRejection(
                    () -> this.securityConfig.getNotLoggedInHandler().handle(soletRequest, soletResponse, this.securityConfig),
                    HttpStatus.UNAUTHORIZED,
                    soletResponse
            );
            return false;
        }

        for (SecuredArea area : matchingAreas) {
            if (!hasAuthority(user, area.getAuthority())) {
                this.handleRejection(
                        () -> this.securityConfig.getNotPrivilegedHandler().handle(soletRequest, soletResponse, this.securityConfig),
                        HttpStatus.FORBIDDEN,
                        soletResponse
                );
                return false;
            }
        }

        return true;
    }

    private void handleRejection(Runnable handler, HttpStatus fallbackStatus, HttpSoletResponse soletResponse)
            throws IOException {
        try {
            handler.run();
        } catch (UnauthorizedException ex) {
            soletResponse.setStatusCode(fallbackStatus);
            soletResponse.addHeader("Content-Type", "text/plain; charset=UTF-8");
            soletResponse.setContent(ex.getMessage() != null ? ex.getMessage() : fallbackStatus.getStatusPhrase());
        }
        if (soletResponse.getStatusCode() == null) {
            soletResponse.setStatusCode(fallbackStatus);
        }
        soletResponse.getOutputStream().write();
    }

    private HttpSession resolveExistingSession(HttpRequest request) {
        if (request.getSession() != null && request.getSession().isValid()) {
            return request.getSession();
        }
        if (this.soletConfig == null) {
            return null;
        }
        final Object storageObj = this.soletConfig.getAttribute(SoletConstants.SOLET_CONFIG_SESSION_STORAGE_KEY);
        if (!(storageObj instanceof HttpSessionStorage sessionStorage)) {
            return null;
        }
        HttpCookie sessionCookie = null;
        if (!this.contextPath.isEmpty() && !"/".equals(this.contextPath)) {
            final String sanitized = this.contextPath.replaceAll("[^a-zA-Z0-9_-]", "_");
            sessionCookie = request.getCookie(SESSION_COOKIE_NAME + "_" + sanitized);
        }
        if (sessionCookie == null) {
            sessionCookie = request.getCookie(SESSION_COOKIE_NAME);
        }
        if (sessionCookie == null || sessionCookie.getValue() == null || sessionCookie.getValue().isBlank()) {
            return null;
        }
        final HttpSession existing = sessionStorage.getSession(sessionCookie.getValue());
        return (existing != null && existing.isValid()) ? existing : null;
    }

    private static boolean hasAuthority(UserDetails user, String authority) {
        if (authority == null || user.getAuthorities() == null) {
            return false;
        }
        return user.getAuthorities().stream()
                .anyMatch(a -> a != null && authority.equals(a.getAuthority()));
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
}
