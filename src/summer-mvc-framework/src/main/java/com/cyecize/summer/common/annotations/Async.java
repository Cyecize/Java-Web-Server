package com.cyecize.summer.common.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a managed service method for asynchronous execution on a Java 25 Virtual Thread
 * when {@link EnableAsync} is active. Supported return types: {@code void}, {@code CompletableFuture<T>},
 * or {@code Future<T>}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Async {
}
