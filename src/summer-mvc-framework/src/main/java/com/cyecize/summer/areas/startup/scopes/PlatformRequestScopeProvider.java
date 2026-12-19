package com.cyecize.summer.areas.startup.scopes;

import com.cyecize.ioc.handlers.ScopeProvider;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Magic-IoC {@link ScopeProvider} for platform request beans
 * ({@code HttpSoletRequest}, {@code HttpSoletResponse}, {@code HttpSession}).
 */
public final class PlatformRequestScopeProvider implements ScopeProvider {

    public static final PlatformRequestScopeProvider REQUEST = new PlatformRequestScopeProvider(RequestContext::getRequest);

    public static final PlatformRequestScopeProvider RESPONSE = new PlatformRequestScopeProvider(RequestContext::getResponse);

    public static final PlatformRequestScopeProvider SESSION = new PlatformRequestScopeProvider(RequestContext::getSession);

    private final Function<RequestContext, Object> extractor;

    private PlatformRequestScopeProvider(Function<RequestContext, Object> extractor) {
        this.extractor = extractor;
    }

    @Override
    public Object get(ServiceDetails serviceDetails, Supplier<Object> objectFactory) {
        final RequestContext ctx = RequestContextHolder.getContext();
        if (ctx == null) {
            return objectFactory.get();
        }
        final Object value = this.extractor.apply(ctx);
        return value != null ? value : objectFactory.get();
    }
}
