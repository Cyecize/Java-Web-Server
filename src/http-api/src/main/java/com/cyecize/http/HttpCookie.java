package com.cyecize.http;

import java.time.Instant;

public interface HttpCookie {

    void setName(String name);

    void setValue(String value);

    void setPath(String path);

    String getName();

    String getValue();

    String getPath();

    default boolean isHttpOnly() {
        return false;
    }

    default void setHttpOnly(boolean httpOnly) {
    }

    default boolean isSecure() {
        return false;
    }

    default void setSecure(boolean secure) {
    }

    default String getSameSite() {
        return null;
    }

    default void setSameSite(String sameSite) {
    }

    default Long getMaxAge() {
        return null;
    }

    default void setMaxAge(Long maxAgeSeconds) {
    }

    default Instant getExpires() {
        return null;
    }

    default void setExpires(Instant expires) {
    }

    String toRFCString();
}
