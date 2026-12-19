package com.cyecize.javache.api;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Security authorization SPI consulted by Toyote before serving static files or SPA fallbacks.
 * <p>
 * Allows application frameworks (such as Summer Security) to enforce path-based authentication
 * and authorization rules on static resources without relying on fragile request-handler order swapping.
 */
@FunctionalInterface
public interface ResourceAccessGuard {

    /**
     * Evaluates whether the client is authorized to access the located static resource.
     * <p>
     * If access is denied, the guard should write the rejection response (e.g., 401/403 or
     * 303 redirect to login) to {@code outputStream} and return {@code false}.
     *
     * @param httpRequest  the parsed {@code HttpRequest}
     * @param httpResponse the current {@code HttpResponse}
     * @param outputStream the client response stream
     * @param sharedData   request-scoped shared data
     * @return {@code true} if Toyote may serve the resource; {@code false} if denied and handled
     */
    boolean canAccess(Object httpRequest,
                      Object httpResponse,
                      OutputStream outputStream,
                      RequestHandlerSharedData sharedData) throws IOException;
}
