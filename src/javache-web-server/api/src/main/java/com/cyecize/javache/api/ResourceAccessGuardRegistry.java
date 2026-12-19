package com.cyecize.javache.api;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe registry bridging server-level static resource handlers (Toyote) with
 * application-level security guards (e.g., Summer Security).
 */
public final class ResourceAccessGuardRegistry {

    private static final CopyOnWriteArrayList<ResourceAccessGuard> GUARDS = new CopyOnWriteArrayList<>();

    private ResourceAccessGuardRegistry() {
    }

    public static void register(ResourceAccessGuard guard) {
        if (guard != null) {
            GUARDS.addIfAbsent(guard);
        }
    }

    public static void unregister(ResourceAccessGuard guard) {
        if (guard != null) {
            GUARDS.remove(guard);
        }
    }

    public static List<ResourceAccessGuard> getGuards() {
        return Collections.unmodifiableList(GUARDS);
    }

    public static void clear() {
        GUARDS.clear();
    }

    /**
     * Runs all registered guards in order. Returns {@code true} only if EVERY guard permits access.
     */
    public static boolean checkAccess(Object httpRequest,
                                      Object httpResponse,
                                      OutputStream outputStream,
                                      RequestHandlerSharedData sharedData) throws IOException {
        for (ResourceAccessGuard guard : GUARDS) {
            if (!guard.canAccess(httpRequest, httpResponse, outputStream, sharedData)) {
                return false;
            }
        }
        return true;
    }
}
