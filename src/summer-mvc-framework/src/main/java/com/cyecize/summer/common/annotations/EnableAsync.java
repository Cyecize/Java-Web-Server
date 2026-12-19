package com.cyecize.summer.common.annotations;

import com.cyecize.ioc.annotations.Import;
import com.cyecize.summer.areas.integrations.async.AsyncAspectHandler;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables asynchronous execution of {@link Async}-annotated methods on Java 25 Virtual Threads.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import(AsyncAspectHandler.class)
public @interface EnableAsync {
}
