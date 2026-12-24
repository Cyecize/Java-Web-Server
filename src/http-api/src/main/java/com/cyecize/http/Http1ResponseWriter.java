package com.cyecize.http;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.cyecize.http.Constants.LINE_SEPARATOR;

/**
 * RFC 9110 / RFC 9112 compliant HTTP/1.1 wire response writer.
 */
public class Http1ResponseWriter implements HttpResponseWriter {

    public static final Http1ResponseWriter INSTANCE = new Http1ResponseWriter();

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String CONTENT_LENGTH = "Content-Length";
    private static final String TRANSFER_ENCODING = "Transfer-Encoding";

    @Override
    public void writeResponse(HttpRequest request, HttpResponse response, OutputStream outputStream) throws IOException {
        final HttpStatus effectiveStatus = Objects.requireNonNullElse(response.getStatusCode(), HttpStatus.OK);
        if (response.getStatusCode() == null) {
            response.setStatusCode(effectiveStatus);
        }

        final byte[] body = response.getContent() != null ? response.getContent() : new byte[0];
        final boolean statusForbidsBody = isBodyForbiddenByStatus(effectiveStatus);
        final boolean isHeadRequest = isHeadRequest(request);

        if (!statusForbidsBody
                && !hasHeader(response, CONTENT_LENGTH)
                && !hasHeader(response, TRANSFER_ENCODING)) {
            response.addHeader(CONTENT_LENGTH, String.valueOf(body.length));
        }

        final byte[] headerBytes = formatHeaderBlock(response).getBytes(StandardCharsets.ISO_8859_1);
        outputStream.write(headerBytes);

        if (!statusForbidsBody && !isHeadRequest && body.length > 0) {
            outputStream.write(body);
        }

        outputStream.flush();
    }

    @Override
    public void writeHeaders(HttpRequest request, HttpResponse response, OutputStream outputStream) throws IOException {
        if (response.getStatusCode() == null) {
            response.setStatusCode(HttpStatus.OK);
        }
        final byte[] headerBytes = formatHeaderBlock(response).getBytes(StandardCharsets.ISO_8859_1);
        outputStream.write(headerBytes);
        outputStream.flush();
    }

    /**
     * Writes an HTTP/1.1 chunk frame for {@code Transfer-Encoding: chunked}.
     */
    public static void writeChunk(OutputStream outputStream, byte[] data, int off, int len) throws IOException {
        if (len <= 0) {
            return;
        }
        final byte[] sizeLine = (Integer.toHexString(len) + LINE_SEPARATOR).getBytes(StandardCharsets.ISO_8859_1);
        outputStream.write(sizeLine);
        outputStream.write(data, off, len);
        outputStream.write(LINE_SEPARATOR.getBytes(StandardCharsets.ISO_8859_1));
    }

    /**
     * Writes the terminating zero-length HTTP/1.1 chunk ({@code 0\r\n\r\n}) and flushes.
     */
    public static void writeFinalChunk(OutputStream outputStream) throws IOException {
        outputStream.write(("0" + LINE_SEPARATOR + LINE_SEPARATOR).getBytes(StandardCharsets.ISO_8859_1));
        outputStream.flush();
    }

    public static boolean isBodyForbiddenByStatus(HttpStatus status) {
        if (status == null) {
            return false;
        }
        final int code = status.getStatusCode();
        return (code >= 100 && code < 200) || code == 204 || code == 304;
    }

    public static boolean isHeadRequest(HttpRequest request) {
        return request != null && "HEAD".equalsIgnoreCase(request.getMethod());
    }

    public static boolean hasHeader(HttpResponse response, String headerName) {
        if (response.getHeaders() == null) {
            return false;
        }
        if (response.getHeaders().containsKey(headerName)) {
            return true;
        }
        for (String key : response.getHeaders().keySet()) {
            if (key != null && key.equalsIgnoreCase(headerName)) {
                return true;
            }
        }
        return false;
    }

    public static String formatHeaderBlock(HttpResponse response) {
        final HttpStatus effectiveStatus = Objects.requireNonNullElse(response.getStatusCode(), HttpStatus.OK);
        final StringBuilder result = new StringBuilder()
                .append(HttpStatus.getResponseLine(effectiveStatus.getStatusCode()))
                .append(LINE_SEPARATOR);

        boolean hasContentType = false;
        if (response.getHeaders() != null) {
            for (Map.Entry<String, String> header : response.getHeaders().entrySet()) {
                final String key = header.getKey();
                String val = header.getValue();
                if (key == null || key.isBlank() || key.indexOf(':') >= 0) {
                    throw new IllegalArgumentException("Invalid response header name: " + key);
                }
                HttpCookieImpl.validateNoControlChars(key, "Header name");
                HttpCookieImpl.validateNoControlChars(val, "Header value");
                if (CONTENT_TYPE.equalsIgnoreCase(key)) {
                    hasContentType = true;
                    val = resolveCharset(val);
                }
                result.append(key).append(": ").append(val != null ? val : "").append(LINE_SEPARATOR);
            }
        }

        if (!hasContentType && !isBodyForbiddenByStatus(effectiveStatus)) {
            result.append(CONTENT_TYPE).append(": text/html; charset=UTF-8").append(LINE_SEPARATOR);
        }

        final Map<String, HttpCookie> cookies = response.getCookies();
        if (cookies != null && !cookies.isEmpty()) {
            for (HttpCookie cookie : cookies.values()) {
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
