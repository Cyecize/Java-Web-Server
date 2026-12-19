package com.cyecize.summer.areas.startup.services;

import com.cyecize.http.HttpSession;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.summer.common.annotations.SessionFactory;
import com.cyecize.summer.common.extensions.SessionScopeFactory;

/**
 * Default service for storing session-scoped beans directly inside {@link HttpSession} attributes.
 * Automatically frees beans when a session expires or is invalidated (preventing memory leaks)
 * while synchronizing only on the individual user's session during creation.
 * <p>
 * This service is bypassed if the user specifies a custom {@link SessionFactory}.
 */
public class DefaultSessionFactory implements SessionScopeFactory<Object> {

    private static final String SESSION_BEAN_PREFIX = "__SUMMER_SESSION_BEAN__:";

    @Override
    public Object getInstance(ServiceDetails serviceDetails, HttpSoletRequest request,
                              DependencyContainer dependencyContainer) {
        final HttpSession session = request.getSession();
        final String attrKey = SESSION_BEAN_PREFIX
                + serviceDetails.getServiceType().getName()
                + ":"
                + (serviceDetails.getInstanceName() != null ? serviceDetails.getInstanceName() : "");

        Object existing = session.getAttribute(attrKey);
        if (existing != null) {
            return existing;
        }

        synchronized (session) {
            existing = session.getAttribute(attrKey);
            if (existing != null) {
                return existing;
            }
            final Object instance = dependencyContainer.getNewInstance(
                    serviceDetails.getServiceType(),
                    serviceDetails.getInstanceName()
            );
            session.addAttribute(attrKey, instance);
            return instance;
        }
    }
}
