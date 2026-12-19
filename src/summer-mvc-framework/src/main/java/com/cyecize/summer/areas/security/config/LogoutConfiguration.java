package com.cyecize.summer.areas.security.config;

import com.cyecize.summer.common.annotations.routing.HttpMethod;

/**
 * Logout endpoint configuration for stateful {@link HttpSecurity}.
 */
public class LogoutConfiguration {

    private boolean enabled = false;
    private String logoutUrl = "/logout";
    private HttpMethod httpMethod = HttpMethod.POST;
    private String logoutSuccessUrl = "/login";
    private boolean invalidateSession = true;

    public LogoutConfiguration logoutUrl(String url) {
        this.enabled = true;
        this.logoutUrl = url;
        return this;
    }

    public LogoutConfiguration method(HttpMethod method) {
        this.httpMethod = method;
        return this;
    }

    public LogoutConfiguration logoutSuccessUrl(String redirectUrl) {
        this.enabled = true;
        this.logoutSuccessUrl = redirectUrl;
        return this;
    }

    public LogoutConfiguration invalidateSession(boolean invalidate) {
        this.invalidateSession = invalidate;
        return this;
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public String getLogoutUrl() {
        return this.logoutUrl;
    }

    public HttpMethod getHttpMethod() {
        return this.httpMethod;
    }

    public String getLogoutSuccessUrl() {
        return this.logoutSuccessUrl;
    }

    public boolean isInvalidateSession() {
        return this.invalidateSession;
    }
}
