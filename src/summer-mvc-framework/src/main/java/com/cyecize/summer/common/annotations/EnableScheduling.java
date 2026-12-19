package com.cyecize.summer.common.annotations;

import com.cyecize.ioc.annotations.Import;
import com.cyecize.summer.areas.integrations.scheduling.ScheduledTaskPostProcessor;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables automatic scheduling of {@link Scheduled}-annotated methods on managed services.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import(ScheduledTaskPostProcessor.class)
public @interface EnableScheduling {
}
