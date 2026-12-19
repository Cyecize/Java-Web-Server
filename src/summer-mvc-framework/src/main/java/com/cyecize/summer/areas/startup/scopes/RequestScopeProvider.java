package com.cyecize.summer.areas.startup.scopes;

import com.cyecize.ioc.handlers.ScopeProvider;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;

import java.util.function.Supplier;

/**
 * Magic-IoC {@link ScopeProvider} for {@code ServiceLifeSpan.REQUEST} beans.
 * Resolves per-request instances from the thread-local {@link RequestContext} without
 * mutating shared {@link ServiceDetails} state.
 */
public final class RequestScopeProvider implements ScopeProvider {

    public static final RequestScopeProvider INSTANCE = new RequestScopeProvider();

    private RequestScopeProvider() {
    }

    @Override
    public Object get(ServiceDetails serviceDetails, Supplier<Object> objectFactory) {
        final RequestContext ctx = RequestContextHolder.getContext();
        if (ctx == null) {
            return objectFactory.get();
        }
        return ctx.getOrCreateRequestBean(serviceDetails, objectFactory);
    }
}
