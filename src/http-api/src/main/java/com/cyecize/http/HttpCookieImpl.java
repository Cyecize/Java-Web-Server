package com.cyecize.http;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

public class HttpCookieImpl implements HttpCookie {

    private String name;

    private String value;

    private String path;

    private boolean httpOnly;

    private boolean secure;

    private String sameSite;

    private Long maxAge;

    private Instant expires;

    public HttpCookieImpl(String name, String value) {
        this.setName(name);
        this.setValue(value);
    }

    @Override
    public void setName(String name) {
        validateCookieName(name);
        this.name = name;
    }

    @Override
    public void setValue(String value) {
        validateCookieAttributeValue(value, "Cookie value");
        this.value = value;
    }

    @Override
    public void setPath(String path) {
        validateCookieAttributeValue(path, "Cookie path");
        this.path = path;
    }

    @Override
    public String getName() {
        return this.name;
    }

    @Override
    public String getValue() {
        return this.value;
    }

    @Override
    public String getPath() {
        return this.path;
    }

    @Override
    public boolean isHttpOnly() {
        return this.httpOnly;
    }

    @Override
    public void setHttpOnly(boolean httpOnly) {
        this.httpOnly = httpOnly;
    }

    @Override
    public boolean isSecure() {
        return this.secure;
    }

    @Override
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    @Override
    public String getSameSite() {
        return this.sameSite;
    }

    @Override
    public void setSameSite(String sameSite) {
        validateCookieAttributeValue(sameSite, "Cookie SameSite");
        this.sameSite = sameSite;
    }

    @Override
    public Long getMaxAge() {
        return this.maxAge;
    }

    @Override
    public void setMaxAge(Long maxAgeSeconds) {
        this.maxAge = maxAgeSeconds;
    }

    @Override
    public Instant getExpires() {
        return this.expires;
    }

    @Override
    public void setExpires(Instant expires) {
        this.expires = expires;
    }

    @Override
    public String toRFCString() {
        final StringBuilder sb = new StringBuilder();
        sb.append(this.getName()).append("=").append(this.getValue() != null ? this.getValue() : "");
        if (this.getPath() != null) {
            sb.append("; Path=").append(this.getPath());
        }
        if (this.maxAge != null) {
            sb.append("; Max-Age=").append(this.maxAge);
        }
        if (this.expires != null) {
            sb.append("; Expires=").append(DateTimeFormatter.RFC_1123_DATE_TIME.format(this.expires.atOffset(ZoneOffset.UTC)));
        }
        if (this.httpOnly) {
            sb.append("; HttpOnly");
        }
        if (this.secure) {
            sb.append("; Secure");
        }
        if (this.sameSite != null && !this.sameSite.isEmpty()) {
            sb.append("; SameSite=").append(this.sameSite);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return this.toRFCString();
    }

    static void validateCookieName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Cookie name must not be null or empty.");
        }
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (!isCookieNameTokenChar(c)) {
                throw new IllegalArgumentException("Cookie name contains illegal character: '" + c + "'.");
            }
        }
    }

    static void validateCookieAttributeValue(String val, String fieldName) {
        if (val == null) {
            return;
        }
        for (int i = 0; i < val.length(); i++) {
            final char c = val.charAt(i);
            if (c < 0x20 || c == 0x7F || c == ';') {
                throw new IllegalArgumentException(fieldName + " contains illegal control or delimiter characters.");
            }
        }
    }

    private static boolean isCookieNameTokenChar(char c) {
        if (c <= 0x20 || c >= 0x7F) {
            return false;
        }
        return switch (c) {
            case '(', ')', '<', '>', '@', ',', ';', ':', '\\', '"', '/', '[', ']', '?', '=', '{', '}' -> false;
            default -> true;
        };
    }

    static void validateNoControlChars(String val, String fieldName) {
        if (val == null) {
            return;
        }
        for (int i = 0; i < val.length(); i++) {
            final char c = val.charAt(i);
            if (c == '\r' || c == '\n' || c == '\0') {
                throw new IllegalArgumentException(fieldName + " contains illegal control characters (CRLF/NUL).");
            }
        }
    }
}
