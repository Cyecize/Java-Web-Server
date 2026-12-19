package com.cyecize.summer.areas.integrations.websocket;

import com.cyecize.http.HttpSession;
import com.cyecize.ioc.annotations.PreDestroy;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.constants.SecurityConstants;
import com.cyecize.websocket.api.HandshakeInterceptor;
import com.cyecize.websocket.api.WebSocketConfigurer;
import com.cyecize.websocket.api.WebSocketHandler;
import com.cyecize.websocket.api.WebSocketHandlerRegistration;
import com.cyecize.websocket.api.WebSocketHandlerRegistry;
import com.cyecize.websocket.registry.WebSocketEndpointRegistry;
import com.cyecize.websocket.registry.WebSocketEndpointRegistry.WebSocketEndpoint;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Imported by {@code @EnableWebSocket}. Invokes all {@link WebSocketConfigurer} beans during
 * Summer startup, wraps {@link HandshakeInterceptor} execution with Summer's thread-local
 * {@link RequestContextHolder} and {@link UserDetailsContextHolder} (so {@code Principal} and
 * {@code HttpSession} work seamlessly inside handshake interceptors), and cleans up on shutdown.
 */
@Service
public class WebSocketBootstrap {

    private final List<WebSocketEndpoint> registeredEndpoints = new ArrayList<>();

    public void initialize(DependencyContainer dependencyContainer, SoletConfig soletConfig) {
        final Collection<ServiceDetails> configurerDetails = dependencyContainer.getImplementations(WebSocketConfigurer.class);
        if (configurerDetails == null || configurerDetails.isEmpty()) {
            return;
        }

        final WebSocketHandlerRegistry registry = new WebSocketHandlerRegistry();
        for (ServiceDetails sd : configurerDetails) {
            final WebSocketConfigurer configurer = (WebSocketConfigurer) sd.getInstance();
            if (configurer != null) {
                configurer.registerWebSocketHandlers(registry);
            }
        }

        final Object prefixAttr = soletConfig != null
                ? soletConfig.getAttribute(SoletConstants.SOLET_CONFIG_APP_NAME_PREFIX)
                : null;
        final String contextPath = prefixAttr != null ? prefixAttr.toString() : "";

        for (WebSocketHandlerRegistration registration : registry.getRegistrations()) {
            final WebSocketHandlerRegistration wrapped = wrapInterceptorsWithSummerContext(registration);
            this.registeredEndpoints.addAll(WebSocketEndpointRegistry.register(wrapped, contextPath, soletConfig));
        }
    }

    @PreDestroy
    public void destroy() {
        WebSocketEndpointRegistry.unregisterAll(this.registeredEndpoints);
        this.registeredEndpoints.clear();
    }

    private static WebSocketHandlerRegistration wrapInterceptorsWithSummerContext(WebSocketHandlerRegistration original) {
        final WebSocketHandlerRegistration wrapped = new WebSocketHandlerRegistration(
                original.getHandler(),
                original.getPaths().toArray(String[]::new)
        );
        wrapped.setMaxMessageSize(original.getMaxMessageSize());
        if (!original.getAllowedOrigins().isEmpty()) {
            wrapped.setAllowedOrigins(original.getAllowedOrigins().toArray(String[]::new));
        }

        for (HandshakeInterceptor interceptor : original.getInterceptors()) {
            wrapped.addInterceptors(new SummerContextHandshakeInterceptor(interceptor));
        }
        return wrapped;
    }

    private static final class SummerContextHandshakeInterceptor implements HandshakeInterceptor {
        private final HandshakeInterceptor delegate;

        private SummerContextHandshakeInterceptor(HandshakeInterceptor delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean beforeHandshake(HttpSoletRequest request,
                                       HttpSoletResponse response,
                                       WebSocketHandler wsHandler,
                                       Map<String, Object> attributes) throws Exception {
            RequestContextHolder.setContext(new RequestContext(request, response));
            try {
                bindUserDetails(request);
                return this.delegate.beforeHandshake(request, response, wsHandler, attributes);
            } finally {
                RequestContextHolder.clear();
            }
        }

        @Override
        public void afterHandshake(HttpSoletRequest request,
                                   HttpSoletResponse response,
                                   WebSocketHandler wsHandler,
                                   Exception exception) {
            RequestContextHolder.setContext(new RequestContext(request, response));
            try {
                bindUserDetails(request);
                this.delegate.afterHandshake(request, response, wsHandler, exception);
            } finally {
                RequestContextHolder.clear();
            }
        }

        private static void bindUserDetails(HttpSoletRequest request) {
            final HttpSession session = request != null ? request.getSession() : null;
            final UserDetails user = session != null
                    ? (UserDetails) session.getAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY)
                    : null;
            UserDetailsContextHolder.setUserDetails(user);
        }
    }
}
