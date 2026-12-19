package com.cyecize.summer.areas.startup.context;

import com.cyecize.summer.areas.security.UserDetailsContextHolder;

/**
 * Thread-local holder for the active {@link RequestContext}.
 * Always bound on entry and cleared in a {@code finally} block in {@code RequestProcessorImpl}.
 */
public final class RequestContextHolder {

    private static final ThreadLocal<RequestContext> CONTEXT = new ThreadLocal<>();

    private RequestContextHolder() {
    }

    public static void setContext(RequestContext context) {
        if (context == null) {
            CONTEXT.remove();
        } else {
            CONTEXT.set(context);
        }
    }

    public static RequestContext getContext() {
        return CONTEXT.get();
    }

    /**
     * Clears both the active {@link RequestContext} and {@link UserDetailsContextHolder}
     * to guarantee zero cross-request context bleed or ThreadLocal memory retention.
     */
    public static void clear() {
        CONTEXT.remove();
        UserDetailsContextHolder.clear();
    }
}
