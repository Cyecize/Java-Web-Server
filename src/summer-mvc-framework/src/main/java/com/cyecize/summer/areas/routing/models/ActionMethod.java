package com.cyecize.summer.areas.routing.models;

import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;

import java.lang.reflect.Method;

public class ActionMethod implements Comparable<ActionMethod> {

    private final String pattern;

    private final String baseRoute;

    private final Method method;

    private final String contentType;

    private final ServiceDetails controller;

    public ActionMethod(String pattern, String baseRoute, Method method, String contentType, ServiceDetails controller) {
        this.pattern = pattern;
        this.baseRoute = baseRoute;
        this.method = method;
        this.contentType = contentType;
        this.controller = controller;
    }

    public String getPattern() {
        return this.pattern;
    }

    public String getBaseRoute() {
        return this.baseRoute;
    }

    public String getContentType() {
        return this.contentType;
    }

    public Method getMethod() {
        return this.method;
    }

    public ServiceDetails getController() {
        return this.controller;
    }

    @Override
    public int compareTo(ActionMethod actionMethod) {
        if (this == actionMethod) {
            return 0;
        }
        if (!this.getMethod().isAnnotationPresent(ExceptionListener.class) ||
                !actionMethod.getMethod().isAnnotationPresent(ExceptionListener.class)) {
            return 0;
        }

        final Class<?> c1 = this.getMethod().getAnnotation(ExceptionListener.class).value();
        final Class<?> c2 = actionMethod.getMethod().getAnnotation(ExceptionListener.class).value();

        if (c1.equals(c2)) {
            return 0;
        }

        // Most specific exception first (subclass < superclass)
        if (c1.isAssignableFrom(c2)) {
            return 1;
        }

        if (c2.isAssignableFrom(c1)) {
            return -1;
        }

        // Strict total ordering by hierarchy depth descending, then class name
        final int depthCmp = Integer.compare(inheritanceDepth(c2), inheritanceDepth(c1));
        if (depthCmp != 0) {
            return depthCmp;
        }
        return c1.getName().compareTo(c2.getName());
    }

    private static int inheritanceDepth(Class<?> cls) {
        int depth = 0;
        Class<?> current = cls;
        while (current != null) {
            depth++;
            current = current.getSuperclass();
        }
        return depth;
    }
}
