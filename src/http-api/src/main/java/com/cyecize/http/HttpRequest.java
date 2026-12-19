package com.cyecize.http;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public interface HttpRequest {

    void setMethod(String method);

    void setRequestURL(String requestUrl);

    void setContentLength(int contentLength);

    default void setContentLengthLong(long contentLength) {
        this.setContentLength((int) Math.min(Math.max(contentLength, 0L), Integer.MAX_VALUE));
    }

    default void setProtocol(String protocol) {
    }

    default void setRawRequestTarget(String rawRequestTarget) {
    }

    default void setRawBodyBytes(byte[] rawBodyBytes) {
    }

    void setRemoteAddress(String address);

    void setSession(HttpSession session);

    void addHeader(String header, String value);

    /**
     * Appends a header value as received on the wire, preserving multiple occurrences for
     * {@link #getHeaderValues(String)} while combining them in {@link #getHeaders()}.
     */
    default void appendHeader(String header, String value) {
        this.addHeader(header, value);
    }

    void addBodyParameter(String parameter, String value);

    void addMultipartFile(MultipartFile multipartFile);

    boolean isResource();

    int getContentLength();

    default long getContentLengthLong() {
        return this.getContentLength();
    }

    default String getProtocol() {
        return Constants.SERVER_HTTP_VERSION;
    }

    default String getRawRequestTarget() {
        return this.getRequestURL();
    }

    default byte[] getRawBodyBytes() {
        return new byte[0];
    }

    default boolean isKeepAlive() {
        final String connection = this.getHeader("Connection");
        final String protocol = this.getProtocol();
        if ("HTTP/1.1".equalsIgnoreCase(protocol)) {
            if (connection == null) {
                return true;
            }
            for (String token : connection.split(",")) {
                if ("close".equalsIgnoreCase(token.trim())) {
                    return false;
                }
            }
            return true;
        }
        if (connection == null) {
            return false;
        }
        for (String token : connection.split(",")) {
            if ("keep-alive".equalsIgnoreCase(token.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    String getRemoteAddress();

    String getMethod();

    String getRequestURL();

    String getHost();

    String getRequestURI();

    String getContentType();

    String getQueryParam(String paramName);

    String getBodyParam(String paramName);

    String get(String paramName);

    String getHeader(String headerName);

    default List<String> getHeaderValues(String headerName) {
        final String val = this.getHeader(headerName);
        return val != null ? List.of(val) : Collections.emptyList();
    }

    HttpSession getSession();

    HttpCookie getCookie(String cookieName);

    List<MultipartFile> getMultipartFiles();

    Map<String, String> getHeaders();

    Map<String, String> getQueryParameters();

    Map<String, String> getBodyParameters();

    Map<String, List<String>> getBodyParametersAsList();

    Map<String, HttpCookie> getCookies();
}
