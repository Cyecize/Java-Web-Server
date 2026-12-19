package com.cyecize.summer.areas.security.annotations;

import com.cyecize.summer.areas.security.enums.AuthorizationType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declarative authorization constraint for controllers, controller action methods,
 * and managed {@code @Service}/{@code @Component} methods (enforced via Magic-IoC AOP).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface PreAuthorize {

    AuthorizationType value() default AuthorizationType.LOGGED_IN;

    /**
     * Single required role/authority (backwards-compatible with 1.3).
     */
    String role() default "";

    /**
     * Multiple allowed roles/authorities (access granted if the authenticated user holds ANY listed role).
     */
    String[] roles() default {};
}
