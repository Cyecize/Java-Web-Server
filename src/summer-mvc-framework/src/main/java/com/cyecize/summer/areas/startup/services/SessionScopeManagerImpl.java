package com.cyecize.summer.areas.startup.services;

import com.cyecize.ioc.models.ServiceBeanDetails;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.summer.common.annotations.SessionFactory;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.common.extensions.SessionScopeFactory;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SessionScopeManagerImpl implements SessionScopeManager {

    private final Map<ServiceDetails, SessionScopeFactory<?>> scopeFactoryByServiceDetails = new ConcurrentHashMap<>();

    private final DefaultSessionFactory defaultSessionFactory = new DefaultSessionFactory();

    private volatile DependencyContainer dependencyContainer;

    @Override
    public void initialize(DependencyContainer dependencyContainer) {
        this.dependencyContainer = dependencyContainer;
        final Collection<ServiceDetails> sessionScopedServices = this.dependencyContainer
                .getServicesByLifeSpan(ServiceLifeSpan.SESSION);

        for (ServiceDetails serviceDetails : sessionScopedServices) {
            this.scopeFactoryByServiceDetails.put(serviceDetails, this.resolveSessionFactory(serviceDetails));
        }
    }

    @Override
    public Object getSessionScopedInstance(ServiceDetails serviceDetails, HttpSoletRequest request) {
        final SessionScopeFactory<?> factory = this.scopeFactoryByServiceDetails.computeIfAbsent(
                serviceDetails,
                this::resolveSessionFactory
        );
        return factory.getInstance(serviceDetails, request, this.dependencyContainer);
    }

    private SessionScopeFactory<?> resolveSessionFactory(ServiceDetails serviceDetails) {
        SessionScopeFactory<?> sessionScopeFactory = null;

        if (serviceDetails instanceof ServiceBeanDetails beanDetails) {
            final Method originMethod = beanDetails.getOriginMethod();
            if (originMethod.isAnnotationPresent(SessionFactory.class)) {
                sessionScopeFactory = this.dependencyContainer.getService(originMethod.getAnnotation(SessionFactory.class).value());
            }
        } else if (serviceDetails.getServiceType().isAnnotationPresent(SessionFactory.class)) {
            final SessionFactory sessionFactory = serviceDetails.getServiceType().getAnnotation(SessionFactory.class);
            sessionScopeFactory = this.dependencyContainer.getService(sessionFactory.value());
        }

        return sessionScopeFactory != null ? sessionScopeFactory : this.defaultSessionFactory;
    }
}
