package com.cyecize.summer.common.annotations;

import com.cyecize.ioc.annotations.Import;
import com.cyecize.summer.areas.integrations.websocket.WebSocketBootstrap;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables native RFC 6455 WebSocket support in a Summer MVC application.
 * Discovers all {@link com.cyecize.websocket.api.WebSocketConfigurer} beans and registers
 * their handlers and {@link com.cyecize.websocket.api.HandshakeInterceptor}s with Javache's
 * native {@code WebSocketRequestHandler} on the main HTTP port.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import(WebSocketBootstrap.class)
public @interface EnableWebSocket {
}
