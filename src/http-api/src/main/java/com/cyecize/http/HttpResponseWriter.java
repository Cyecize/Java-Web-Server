package com.cyecize.http;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Transport-level HTTP response writer abstraction.
 * <p>
 * Decouples the protocol-independent {@link HttpResponse} data model from wire serialization
 * (HTTP/1.1 today via {@link Http1ResponseWriter}, leaving a clean seam for future HTTP/2 framing).
 */
public interface HttpResponseWriter {

    /**
     * Writes a complete response (status line, headers, and body if permitted by the HTTP method/status)
     * and flushes the output stream.
     */
    void writeResponse(HttpRequest request, HttpResponse response, OutputStream outputStream) throws IOException;

    /**
     * Writes only the status line and headers (without body) and flushes.
     * Used when the caller will stream the response payload separately.
     */
    void writeHeaders(HttpRequest request, HttpResponse response, OutputStream outputStream) throws IOException;
}
