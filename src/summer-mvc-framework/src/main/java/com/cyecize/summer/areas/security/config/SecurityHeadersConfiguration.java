package com.cyecize.summer.areas.security.config;

/**
 * Default HTTP security headers applied by {@code SecurityHeadersFilter}.
 */
public class SecurityHeadersConfiguration {

    private boolean enabled = true;
    private boolean contentTypeOptionsNosniff = true;
    private String frameOptions = "DENY";
    private String referrerPolicy = "no-referrer";
    private String hstsHeader = null;

    public SecurityHeadersConfiguration disable() {
        this.enabled = false;
        return this;
    }

    public SecurityHeadersConfiguration frameOptionsDeny() {
        this.frameOptions = "DENY";
        return this;
    }

    public SecurityHeadersConfiguration frameOptionsSameOrigin() {
        this.frameOptions = "SAMEORIGIN";
        return this;
    }

    public SecurityHeadersConfiguration frameOptionsDisable() {
        this.frameOptions = null;
        return this;
    }

    public SecurityHeadersConfiguration referrerPolicy(String policy) {
        this.referrerPolicy = policy;
        return this;
    }

    public SecurityHeadersConfiguration contentTypeOptionsNosniff(boolean enabled) {
        this.contentTypeOptionsNosniff = enabled;
        return this;
    }

    public SecurityHeadersConfiguration hsts(long maxAgeSeconds, boolean includeSubDomains) {
        this.hstsHeader = "max-age=" + maxAgeSeconds + (includeSubDomains ? "; includeSubDomains" : "");
        return this;
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public boolean isContentTypeOptionsNosniff() {
        return this.contentTypeOptionsNosniff;
    }

    public String getFrameOptions() {
        return this.frameOptions;
    }

    public String getReferrerPolicy() {
        return this.referrerPolicy;
    }

    public String getHstsHeader() {
        return this.hstsHeader;
    }
}
