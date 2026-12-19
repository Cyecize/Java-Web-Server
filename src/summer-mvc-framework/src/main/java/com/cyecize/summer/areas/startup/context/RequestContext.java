package com.cyecize.summer.areas.startup.context;

import com.cyecize.http.HttpSession;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Per-request isolated context stored in {@link RequestContextHolder} for the lifetime of a
 * single HTTP request on its handling thread (including Java 25 Virtual Threads).
 * <p>
 * Holds the request/response/session instances, per-request scoped beans (backing
 * {@code ServiceLifeSpan.REQUEST} proxies), and per-request flash services (such as active exceptions).
 */
public class RequestContext {

    private final HttpSoletRequest request;

    private final HttpSoletResponse response;

    private final Map<ServiceDetails, Object> requestScopedBeans = new HashMap<>();

    private final List<Object> flashServices = new ArrayList<>();

    private boolean userDetailsModified;

    public RequestContext(HttpSoletRequest request, HttpSoletResponse response) {
        this.request = request;
        this.response = response;
    }

    public HttpSoletRequest getRequest() {
        return this.request;
    }

    public HttpSoletResponse getResponse() {
        return this.response;
    }

    public HttpSession getSession() {
        return this.request != null ? this.request.getSession() : null;
    }

    public Object getOrCreateRequestBean(ServiceDetails serviceDetails, Supplier<Object> factory) {
        Object existing = this.requestScopedBeans.get(serviceDetails);
        if (existing == null && !this.requestScopedBeans.containsKey(serviceDetails)) {
            existing = factory.get();
            this.requestScopedBeans.put(serviceDetails, existing);
        }
        return existing;
    }

    public void clearRequestScopedBeans() {
        this.requestScopedBeans.clear();
    }

    public void addFlashService(Object service) {
        if (service != null) {
            this.flashServices.add(service);
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T getFlashService(Class<?> serviceType) {
        for (Object flashService : this.flashServices) {
            if (serviceType.isAssignableFrom(flashService.getClass())) {
                return (T) flashService;
            }
        }
        return null;
    }

    public void clearFlashServices() {
        this.flashServices.clear();
    }

    public void markUserDetailsModified() {
        this.userDetailsModified = true;
    }

    public boolean isUserDetailsModified() {
        return this.userDetailsModified;
    }
}
