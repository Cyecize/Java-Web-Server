package com.cyecize.http;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

public class HttpResponseImpl implements HttpResponse {

    private HttpStatus statusCode;

    private byte[] content;

    private final Map<String, String> headers;

    private final Map<String, HttpCookie> cookies;

    public HttpResponseImpl() {
        this.setContent(new byte[0]);
        this.headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        this.cookies = new HashMap<>();
    }

    @Override
    public void setStatusCode(HttpStatus statusCode) {
        this.statusCode = statusCode;
    }

    @Override
    public void setContent(String content) {
        this.content = content != null ? content.getBytes(StandardCharsets.UTF_8) : new byte[0];
    }

    @Override
    public void setContent(byte[] content) {
        this.content = content != null ? content : new byte[0];
    }

    @Override
    public void addHeader(String header, String value) {
        if (header == null || header.isBlank()) {
            throw new IllegalArgumentException("Header name must not be null or blank.");
        }
        HttpCookieImpl.validateNoControlChars(header, "Header name");
        HttpCookieImpl.validateNoControlChars(value, "Header value");
        if (header.indexOf(':') >= 0) {
            throw new IllegalArgumentException("Header name must not contain ':'.");
        }
        this.headers.put(header.trim(), value != null ? value : "");
    }

    @Override
    public void addCookie(String name, String value) {
        this.cookies.put(name, new HttpCookieImpl(name, value));
    }

    @Override
    public void addCookie(HttpCookie cookie) {
        this.cookies.put(cookie.getName(), cookie);
    }

    @Override
    public String getResponse() {
        return this.getHeaderString() + new String(this.getContent(), StandardCharsets.UTF_8);
    }

    @Override
    public HttpStatus getStatusCode() {
        return this.statusCode;
    }

    @Override
    public byte[] getContent() {
        return this.content;
    }

    @Override
    public byte[] getBytes() {
        final byte[] headerBytes = this.getHeaderString().getBytes(StandardCharsets.ISO_8859_1);
        final byte[] body = this.getContent();
        if (body.length == 0) {
            return headerBytes;
        }
        final byte[] result = new byte[headerBytes.length + body.length];
        System.arraycopy(headerBytes, 0, result, 0, headerBytes.length);
        System.arraycopy(body, 0, result, headerBytes.length, body.length);
        return result;
    }

    @Override
    public Map<String, String> getHeaders() {
        return this.headers;
    }

    @Override
    public String getHeader(String headerName) {
        return this.headers.get(headerName);
    }

    @Override
    public Map<String, HttpCookie> getCookies() {
        return this.cookies;
    }

    /**
     * Formats the HTTP/1.1 header block without mutating {@link #headers}.
     */
    public String getHeaderString() {
        return Http1ResponseWriter.formatHeaderBlock(this);
    }
}
