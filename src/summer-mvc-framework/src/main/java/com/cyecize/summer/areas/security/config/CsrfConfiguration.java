package com.cyecize.summer.areas.security.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Double-submit cookie / header / form-field CSRF configuration for stateful web apps.
 */
public class CsrfConfiguration {

    private boolean enabled = false;
    private String cookieName = "XSRF-TOKEN";
    private String headerName = "X-XSRF-TOKEN";
    private String parameterName = "_csrf";
    private final List<String> ignoredPatterns = new ArrayList<>();

    public CsrfConfiguration enable() {
        this.enabled = true;
        return this;
    }

    public CsrfConfiguration disable() {
        this.enabled = false;
        return this;
    }

    public CsrfConfiguration cookieName(String cookieName) {
        this.cookieName = cookieName;
        return this;
    }

    public CsrfConfiguration headerName(String headerName) {
        this.headerName = headerName;
        return this;
    }

    public CsrfConfiguration parameterName(String parameterName) {
        this.parameterName = parameterName;
        return this;
    }

    public CsrfConfiguration ignoringRequestMatchers(String... antPatterns) {
        if (antPatterns != null) {
            this.ignoredPatterns.addAll(Arrays.asList(antPatterns));
        }
        return this;
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public String getCookieName() {
        return this.cookieName;
    }

    public String getHeaderName() {
        return this.headerName;
    }

    public String getParameterName() {
        return this.parameterName;
    }

    public List<String> getIgnoredPatterns() {
        return Collections.unmodifiableList(this.ignoredPatterns);
    }
}
