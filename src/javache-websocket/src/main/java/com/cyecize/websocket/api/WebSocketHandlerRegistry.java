package com.cyecize.websocket.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class WebSocketHandlerRegistry {

    private final List<WebSocketHandlerRegistration> registrations = new ArrayList<>();

    public WebSocketHandlerRegistration addHandler(WebSocketHandler webSocketHandler, String... paths) {
        final WebSocketHandlerRegistration registration = new WebSocketHandlerRegistration(webSocketHandler, paths);
        this.registrations.add(registration);
        return registration;
    }

    public List<WebSocketHandlerRegistration> getRegistrations() {
        return Collections.unmodifiableList(this.registrations);
    }
}
