package com.cyecize.http;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class HttpSessionImpl implements HttpSession {

    private final Map<String, Object> sessionAttributes;

    private final String sessionId;

    private volatile boolean isSessionValid;

    private final long createdAtMillis;

    private volatile long lastAccessedAtMillis;

    public HttpSessionImpl() {
        this.isSessionValid = true;
        this.sessionId = UUID.randomUUID().toString();
        this.sessionAttributes = new ConcurrentHashMap<>();
        final long now = System.currentTimeMillis();
        this.createdAtMillis = now;
        this.lastAccessedAtMillis = now;
    }

    @Override
    public void invalidate() {
        this.isSessionValid = false;
        this.sessionAttributes.clear();
    }

    @Override
    public void addAttribute(String name, Object attribute) {
        if (name == null) {
            return;
        }
        if (attribute == null) {
            this.sessionAttributes.remove(name);
        } else {
            this.sessionAttributes.put(name, attribute);
        }
        this.touch();
    }

    @Override
    public boolean isValid() {
        return this.isSessionValid;
    }

    @Override
    public String getId() {
        return this.sessionId;
    }

    @Override
    public Object getAttribute(String key) {
        if (key == null) {
            return null;
        }
        this.touch();
        return this.sessionAttributes.get(key);
    }

    @Override
    public Map<String, Object> getAttributes() {
        return this.sessionAttributes;
    }

    public long getCreatedAtMillis() {
        return this.createdAtMillis;
    }

    public long getLastAccessedAtMillis() {
        return this.lastAccessedAtMillis;
    }

    public void touch() {
        this.lastAccessedAtMillis = System.currentTimeMillis();
    }

    public boolean isExpired(long maxInactiveIntervalMillis) {
        return maxInactiveIntervalMillis > 0
                && (System.currentTimeMillis() - this.lastAccessedAtMillis) > maxInactiveIntervalMillis;
    }
}
