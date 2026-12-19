package com.cyecize.summer.common.annotations;

import com.cyecize.ioc.annotations.Import;
import com.cyecize.summer.areas.integrations.mapstruct.MapStructServiceRegistrar;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables automatic discovery and Magic-IoC registration of MapStruct {@code @Mapper}
 * implementations ({@code *Impl}), supporting {@code default}, {@code jsr330}, {@code jakarta},
 * and {@code jakarta-cdi} component models (including DI {@code uses = ...} injection).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import(MapStructServiceRegistrar.class)
public @interface EnableMapStruct {
}
