package com.cyecize.javache.embedded.internal;

import com.cyecize.ioc.annotations.Service;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Custom component annotation used to map services that are only
 * intended for Javache Embedded.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface JavacheEmbeddedComponent {

}
