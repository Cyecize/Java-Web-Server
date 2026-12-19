package com.cyecize.broccolina.services;

import com.cyecize.broccolina.BroccolinaConstants;
import com.cyecize.http.HttpCookie;
import com.cyecize.http.HttpCookieImpl;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpSessionImpl;
import com.cyecize.http.HttpSessionStorage;
import com.cyecize.http.HttpSessionStorageImpl;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.solet.HttpSoletRequest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;

@Service
public class SessionManagementServiceImpl implements SessionManagementService {

    private static final String SESSION_COOKIE_NAME = "JAVACHE_SESSION_ID";

    private final HttpSessionStorage sessionStorage;

    public SessionManagementServiceImpl() {
        this.sessionStorage = new HttpSessionStorageImpl();
    }

    @Override
    public void initSessionIfExistent(HttpSoletRequest request) {
        final String cookieName = this.getSessionCookieName(request);
        final HttpCookie cookie = request.getCookies().get(cookieName);

        if (cookie != null && cookie.getValue() != null) {
            final HttpSession session = this.sessionStorage.getSession(cookie.getValue());
            if (this.isSessionValid(session)) {
                request.setSession(session);
                return;
            }
            request.getCookies().remove(cookieName);
        }

        this.addNewSession(request);
    }

    @Override
    public void sendSessionIfExistent(HttpSoletRequest request, HttpResponse response) {
        if (request.getSession() == null) {
            return;
        }

        final HttpSession session = request.getSession();
        final String cookieName = this.getSessionCookieName(request);
        final boolean secureRequest = isSecureRequest(request);

        if (session.isValid()) {
            // Only persist & emit cookie if session already exists in storage or has attributes set
            final boolean alreadyStored = this.sessionStorage.getSession(session.getId()) != null;
            if (!alreadyStored && session.getAttributes().isEmpty()) {
                return;
            }
            if (!alreadyStored) {
                this.sessionStorage.addSession(session);
            }

            final HttpCookieImpl cookie = new HttpCookieImpl(cookieName, session.getId());
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setSecure(secureRequest);
            cookie.setSameSite("Lax");
            cookie.setMaxAge(TimeUnit.DAYS.toSeconds(BroccolinaConstants.SESSION_EXPIRE_DAYS));
            cookie.setExpires(Instant.now().plus(BroccolinaConstants.SESSION_EXPIRE_DAYS, ChronoUnit.DAYS));

            response.addCookie(cookie);
        } else {
            final HttpCookieImpl expired = new HttpCookieImpl(cookieName, "");
            expired.setPath("/");
            expired.setHttpOnly(true);
            expired.setSecure(secureRequest);
            expired.setSameSite("Lax");
            expired.setMaxAge(0L);
            expired.setExpires(Instant.EPOCH);
            response.addCookie(expired);
        }
    }

    @Override
    public void clearInvalidSessions() {
        this.sessionStorage.refreshSessions();
    }

    @Override
    public HttpSessionStorage getSessionStorage() {
        return this.sessionStorage;
    }

    private void addNewSession(HttpSoletRequest request) {
        request.setSession(new HttpSessionImpl());
    }

    private boolean isSessionValid(HttpSession session) {
        return session != null && session.isValid();
    }

    private String getSessionCookieName(HttpSoletRequest request) {
        final String ctx = request.getContextPath();
        if (ctx == null || ctx.isEmpty() || "/".equals(ctx)) {
            return SESSION_COOKIE_NAME;
        }
        final String sanitized = ctx.replaceAll("[^a-zA-Z0-9_-]", "_");
        return SESSION_COOKIE_NAME + "_" + sanitized;
    }

    private static boolean isSecureRequest(HttpSoletRequest request) {
        final String forwardedProto = request.getHeader("X-Forwarded-Proto");
        if (forwardedProto != null && !forwardedProto.isBlank()) {
            final int comma = forwardedProto.indexOf(',');
            final String first = (comma >= 0 ? forwardedProto.substring(0, comma) : forwardedProto).trim();
            return "https".equalsIgnoreCase(first);
        }
        return false;
    }
}
