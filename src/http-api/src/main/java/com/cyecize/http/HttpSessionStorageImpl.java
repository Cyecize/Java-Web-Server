package com.cyecize.http;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class HttpSessionStorageImpl implements HttpSessionStorage {

    public static final long DEFAULT_SESSION_TTL_MILLIS = TimeUnit.HOURS.toMillis(24);

    private final ConcurrentHashMap<String, HttpSession> sessions;

    private final long sessionTtlMillis;

    public HttpSessionStorageImpl() {
        this(DEFAULT_SESSION_TTL_MILLIS);
    }

    public HttpSessionStorageImpl(long sessionTtlMillis) {
        this.sessions = new ConcurrentHashMap<>();
        this.sessionTtlMillis = sessionTtlMillis;
    }

    @Override
    public void addSession(HttpSession session) {
        if (session == null || session.getId() == null) {
            return;
        }
        this.sessions.putIfAbsent(session.getId(), session);
    }

    @Override
    public void refreshSessions() {
        this.sessions.entrySet().removeIf(entry -> {
            final HttpSession session = entry.getValue();
            if (!session.isValid()) {
                return true;
            }
            if (session instanceof HttpSessionImpl impl && impl.isExpired(this.sessionTtlMillis)) {
                impl.invalidate();
                return true;
            }
            return false;
        });
    }

    @Override
    public HttpSession getSession(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        final HttpSession session = this.sessions.get(sessionId);
        if (session instanceof HttpSessionImpl impl) {
            if (!impl.isValid() || impl.isExpired(this.sessionTtlMillis)) {
                impl.invalidate();
                this.sessions.remove(sessionId, session);
                return null;
            }
            impl.touch();
        }
        return session;
    }

    @Override
    public Map<String, HttpSession> getAllSessions() {
        return Collections.unmodifiableMap(this.sessions);
    }
}
