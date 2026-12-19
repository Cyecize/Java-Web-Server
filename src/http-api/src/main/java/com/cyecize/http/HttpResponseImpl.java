package com.cyecize.http;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import static com.cyecize.http.Constants.LINE_SEPARATOR;

public class HttpResponseImpl implements HttpResponse {

    private static final String CONTENT_TYPE = "Content-Type";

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

    /**
     * Formats the HTTP/1.1 header block without mutating {@link #headers}.
     */
    public String getHeaderString() {
        final HttpStatus effectiveStatus = Objects.requireNonNullElse(this.getStatusCode(), HttpStatus.OK);
        final StringBuilder result = new StringBuilder()
                .append(HttpStatus.getResponseLine(effectiveStatus.getStatusCode()))
                .append(LINE_SEPARATOR);

        boolean hasContentType = false;
        for (Map.Entry<String, String> header : this.headers.entrySet()) {
            final String key = header.getKey();
            String val = header.getValue();
            if (CONTENT_TYPE.equalsIgnoreCase(key)) {
                hasContentType = true;
                val = resolveCharset(val);
            }
            result.append(key).append(": ").append(val).append(LINE_SEPARATOR);
        }

        if (!hasContentType
                && effectiveStatus != HttpStatus.NO_CONTENT
                && effectiveStatus != HttpStatus.NOT_MODIFIED
                && effectiveStatus != HttpStatus.SWITCHING_PROTOCOLS) {
            result.append(CONTENT_TYPE).append(": text/html; charset=UTF-8").append(LINE_SEPARATOR);
        }

        if (!this.cookies.isEmpty()) {
            for (HttpCookie cookie : this.cookies.values()) {
                result.append("Set-Cookie: ").append(cookie.toRFCString()).append(LINE_SEPARATOR);
            }
        }

        result.append(LINE_SEPARATOR);
        return result.toString();
    }

    private static String resolveCharset(String contentType) {
        if (contentType == null) {
            return "text/html; charset=UTF-8";
        }
        final String lower = contentType.toLowerCase(Locale.ROOT);
        if (lower.contains("charset")) {
            return contentType;
        }
        if (isTextualMediaType(lower)) {
            return contentType + "; charset=UTF-8";
        }
        return contentType;
    }

    private static boolean isTextualMediaType(String lowerContentType) {
        final int semi = lowerContentType.indexOf(';');
        final String mediaType = (semi >= 0 ? lowerContentType.substring(0, semi) : lowerContentType).trim();
        return mediaType.startsWith("text/")
                || mediaType.equals("application/json")
                || mediaType.equals("application/xml")
                || mediaType.equals("application/javascript")
                || mediaType.equals("application/x-www-form-urlencoded")
                || mediaType.endsWith("+json")
                || mediaType.endsWith("+xml");
    }
}
