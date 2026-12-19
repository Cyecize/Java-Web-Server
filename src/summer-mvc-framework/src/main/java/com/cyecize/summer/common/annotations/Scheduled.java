package com.cyecize.summer.common.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Schedules a zero-argument method on a managed service for periodic background execution
 * when {@link EnableScheduling} is active.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Scheduled {

    /**
     * Execute periodically at a fixed rate in milliseconds between invocation starts.
     */
    long fixedRate() default -1;

    /**
     * Execute periodically with a fixed delay in milliseconds between completion of one run and start of the next.
     */
    long fixedDelay() default -1;

    /**
     * Delay in milliseconds before the first execution.
     */
    long initialDelay() default 0;
}
