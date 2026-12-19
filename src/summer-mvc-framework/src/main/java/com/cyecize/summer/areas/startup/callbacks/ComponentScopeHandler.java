package com.cyecize.summer.areas.startup.callbacks;

import com.cyecize.http.HttpSession;
import com.cyecize.ioc.enums.ScopeType;
import com.cyecize.ioc.events.ServiceDetailsCreated;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.startup.scopes.PlatformRequestScopeProvider;
import com.cyecize.summer.areas.startup.scopes.RequestScopeProvider;
import com.cyecize.summer.areas.startup.scopes.SessionScopeProvider;
import com.cyecize.summer.common.enums.ServiceLifeSpan;

import java.lang.annotation.Annotation;

public class ComponentScopeHandler implements ServiceDetailsCreated {

    private static final String LIFESPAN_METHOD_NAME = "lifespan";

    private final SessionScopeProvider sessionScopeProvider;

    public ComponentScopeHandler() {
        this(new SessionScopeProvider());
    }

    public ComponentScopeHandler(SessionScopeProvider sessionScopeProvider) {
        this.sessionScopeProvider = sessionScopeProvider;
    }

    @Override
    public void serviceDetailsCreated(ServiceDetails serviceDetails) {
        final Class<?> serviceType = serviceDetails.getServiceType();
        if (serviceType == HttpSoletRequest.class) {
            serviceDetails.setScopeType(ScopeType.PROXY);
            serviceDetails.setScopeProvider(PlatformRequestScopeProvider.REQUEST);
            return;
        }
        if (serviceType == HttpSoletResponse.class) {
            serviceDetails.setScopeType(ScopeType.PROXY);
            serviceDetails.setScopeProvider(PlatformRequestScopeProvider.RESPONSE);
            return;
        }
        if (serviceType == HttpSession.class) {
            serviceDetails.setScopeType(ScopeType.PROXY);
            serviceDetails.setScopeProvider(PlatformRequestScopeProvider.SESSION);
            return;
        }

        if (serviceDetails.getAnnotation() == null || !this.isLifespanMethodPresent(serviceDetails.getAnnotation())) {
            return;
        }

        final ServiceLifeSpan lifeSpan = this.getAnnotationValue(serviceDetails.getAnnotation());
        serviceDetails.setScopeType(lifeSpan.getScopeType());

        if (lifeSpan == ServiceLifeSpan.REQUEST) {
            serviceDetails.setScopeProvider(RequestScopeProvider.INSTANCE);
        } else if (lifeSpan == ServiceLifeSpan.SESSION) {
            serviceDetails.setScopeProvider(this.sessionScopeProvider);
        }
    }

    private boolean isLifespanMethodPresent(Annotation annotation) {
        try {
            annotation.annotationType().getMethod(LIFESPAN_METHOD_NAME);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private ServiceLifeSpan getAnnotationValue(Annotation annotation) {
        try {
            return (ServiceLifeSpan) annotation.annotationType().getMethod(LIFESPAN_METHOD_NAME).invoke(annotation);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
