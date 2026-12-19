package com.cyecize.summer.areas.security.aspects;

import com.cyecize.ioc.handlers.MethodInvocationChain;
import com.cyecize.ioc.handlers.ServiceMethodAspectHandler;
import com.cyecize.summer.areas.security.annotations.PreAuthorize;
import com.cyecize.summer.areas.security.enums.AuthorizationType;
import com.cyecize.summer.areas.security.exceptions.UnauthorizedException;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.Controller;
import com.cyecize.summer.common.annotations.RestController;

import java.lang.reflect.Method;

/**
 * Magic-IoC AOP aspect enforcing {@link PreAuthorize} on non-controller {@code @Service}/{@code @Component}
 * methods (controller methods are enforced by {@code SecurityInterceptor} with configured entry points).
 */
@Component
public class PreAuthorizeAspectHandler implements ServiceMethodAspectHandler<PreAuthorize> {

    private final Principal principal;

    @Autowired
    public PreAuthorizeAspectHandler(Principal principal) {
        this.principal = principal;
    }

    @Override
    public Object proceed(PreAuthorize annotation, Method method, Object[] params, MethodInvocationChain invocationChain)
            throws Exception {
        final Class<?> declaringClass = method.getDeclaringClass();
        if (declaringClass.isAnnotationPresent(Controller.class) || declaringClass.isAnnotationPresent(RestController.class)) {
            return invocationChain.proceed();
        }

        if (!isAuthorized(annotation, this.principal)) {
            throw new UnauthorizedException("Access denied to " + declaringClass.getSimpleName() + "." + method.getName());
        }

        return invocationChain.proceed();
    }

    public static boolean isAuthorized(PreAuthorize annotation, Principal principal) {
        if (annotation == null) {
            return true;
        }
        final boolean hasRoleConstraint = !annotation.role().isEmpty() || annotation.roles().length > 0;
        if (annotation.value() == AuthorizationType.ANY && !hasRoleConstraint) {
            return true;
        }
        if (annotation.value() == AuthorizationType.ANONYMOUS) {
            return !principal.isUserPresent();
        }
        if (!principal.isUserPresent()) {
            return false;
        }
        if (!annotation.role().isEmpty() && !principal.hasRole(annotation.role())) {
            return false;
        }
        if (annotation.roles().length > 0 && !principal.hasAnyRole(annotation.roles())) {
            return false;
        }
        return true;
    }
}
