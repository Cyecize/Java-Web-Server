package com.cyecize.summer.common.annotations;

import com.cyecize.summer.common.enums.ServiceLifeSpan;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Convenience controller stereotype for REST/JSON APIs.
 * Defaults {@code produces} to {@code application/json} and writes return values directly
 * (never interpreting {@code String} return values as {@code template:} or {@code redirect:}).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RestController {
    ServiceLifeSpan lifespan() default ServiceLifeSpan.SINGLETON;
}
