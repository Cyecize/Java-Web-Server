package com.cyecize.summer.common.annotations.routing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds the raw HTTP request body (typically JSON) to a controller method parameter using
 * Jackson's {@code ObjectMapper}, supporting generic types ({@code List<T>}, {@code Map<K, V>})
 * and Java records. Combine with {@code @Valid} to validate the deserialized object.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface RequestBody {
    boolean required() default true;
}
