package com.cyecize.broccolina.services;

import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpSessionImpl;
import com.cyecize.http.HttpSessionStorageImpl;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.solet.BaseHttpSolet;
import com.cyecize.solet.HttpSolet;
import com.cyecize.solet.HttpSoletRequestImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BroccolinaSessionAndRoutingTest {

    private static final JavacheConfigService ROOT_CFG = new JavacheConfigService() {
        @Override public void addConfigParam(String p, Object v) {}
        @Override public void addConfigParam(JavacheConfigValue p, Object v) {}
        @Override public <T> T getConfigParam(String p, Class<T> t) { return null; }
        @Override public <T> T getConfigParam(JavacheConfigValue p, Class<T> t) { return null; }
        @Override public Object getConfigParam(JavacheConfigValue p) { return null; }
        @Override public String getConfigParamString(String p) { return "ROOT"; }
        @Override public String getConfigParamString(JavacheConfigValue p) { return "ROOT"; }
        @Override public Map<String, Object> getConfigParams() { return Map.of(); }
        @Override public List<String> getRequestHandlerPriority() { return List.of(); }
    };

    @Test
    void wildcardSubRouteMatchesAndPrefixCollisionDoesNotTrigger() {
        HttpSolet adminSolet = new BaseHttpSolet() {};
        HttpSolet rootSolet = new BaseHttpSolet() {};

        SoletCandidateFinderImpl finder = new SoletCandidateFinderImpl(ROOT_CFG);
        finder.init(
                Map.of("/admin/*", adminSolet, "/*", rootSolet),
                List.of("/ROOT", "/app")
        );

        HttpRequestImpl adminRaw = new HttpRequestImpl();
        adminRaw.setRequestURL("/admin/users/42");
        HttpSoletRequestImpl adminReq = new HttpSoletRequestImpl(adminRaw);
        assertSame(adminSolet, finder.findSoletCandidate(adminReq), "Wildcard /admin/* must match /admin/users/42");

        // /apple must NOT get contextPath="/app"
        HttpRequestImpl appleRaw = new HttpRequestImpl();
        appleRaw.setRequestURL("/apple/pie");
        HttpSoletRequestImpl appleReq = new HttpSoletRequestImpl(appleRaw);
        assertSame(rootSolet, finder.findSoletCandidate(appleReq));
        assertEquals("", appleReq.getContextPath());
    }

    @Test
    void sessionStorageExpiresIdleSessionsAndCookieHasSecurityFlags() throws Exception {
        HttpSessionStorageImpl storage = new HttpSessionStorageImpl(30); // 30ms TTL
        HttpSessionImpl s = new HttpSessionImpl();
        s.addAttribute("user", "alice");
        storage.addSession(s);
        assertNotNull(storage.getSession(s.getId()));
        assertNull(storage.getSession(null), "Null sessionId lookup must not throw NPE");

        Thread.sleep(50);
        storage.refreshSessions();
        assertNull(storage.getSession(s.getId()), "Expired session must be evicted");

        // Verify SessionManagementService emits HttpOnly + SameSite=Lax + valid cookie name
        SessionManagementServiceImpl mgr = new SessionManagementServiceImpl();
        HttpRequestImpl raw = new HttpRequestImpl();
        raw.setRequestURL("/blog/post");
        HttpSoletRequestImpl req = new HttpSoletRequestImpl(raw);
        req.setContextPath("/blog");
        mgr.initSessionIfExistent(req);
        req.getSession().addAttribute("k", "v");

        HttpResponseImpl res = new HttpResponseImpl();
        mgr.sendSessionIfExistent(req, res);
        String headers = res.getHeaderString();
        assertTrue(headers.contains("Set-Cookie: JAVACHE_SESSION_ID__blog="));
        assertTrue(headers.contains("HttpOnly"));
        assertTrue(headers.contains("SameSite=Lax"));
        assertFalse(headers.contains("JAVACHE_SESSION_ID/"), "Cookie name must not contain illegal '/'");
    }

    @Test
    void cookielessEmptySessionIsNotPersistedToPreventOomDos() {
        SessionManagementServiceImpl mgr = new SessionManagementServiceImpl();
        HttpRequestImpl raw = new HttpRequestImpl();
        raw.setRequestURL("/api/ping");
        HttpSoletRequestImpl req = new HttpSoletRequestImpl(raw);
        req.setContextPath("");
        mgr.initSessionIfExistent(req);

        HttpResponseImpl res = new HttpResponseImpl();
        mgr.sendSessionIfExistent(req, res);
        assertTrue(mgr.getSessionStorage().getAllSessions().isEmpty(),
                "Empty untouched sessions must not be stored in memory (prevents OOM DoS)");
    }
}
