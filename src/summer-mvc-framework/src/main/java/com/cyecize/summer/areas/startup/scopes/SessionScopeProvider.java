package com.cyecize.summer.areas.startup.scopes;

import com.cyecize.ioc.handlers.ScopeProvider;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.areas.startup.services.SessionScopeManager;

import java.util.function.Supplier;

/**
 * Magic-IoC {@link ScopeProvider} for {@code ServiceLifeSpan.SESSION} beans.
 * Delegates on-demand to {@link SessionScopeManager} using the current thread's
 * {@link RequestContext} so concurrent requests from different sessions never collide.
 */
public class SessionScopeProvider implements ScopeProvider {

    private volatile SessionScopeManager sessionScopeManager;

    public void setSessionScopeManager(SessionScopeManager sessionScopeManager) {
        this.sessionScopeManager = sessionScopeManager;
    }

    @Override
    public Object get(ServiceDetails serviceDetails, Supplier<Object> objectFactory) {
        final RequestContext ctx = RequestContextHolder.getContext();
        final SessionScopeManager manager = this.sessionScopeManager;
        if (ctx == null || ctx.getRequest() == null || ctx.getRequest().getSession() == null || manager == null) {
            return objectFactory.get();
        }
        return manager.getSessionScopedInstance(serviceDetails, ctx.getRequest(), objectFactory);
    }
}
