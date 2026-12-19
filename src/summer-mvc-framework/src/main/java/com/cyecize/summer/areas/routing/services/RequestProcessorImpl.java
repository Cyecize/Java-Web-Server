package com.cyecize.summer.areas.routing.services;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpSession;
import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.solet.SoletLogger;
import com.cyecize.summer.areas.routing.exceptions.ActionInvocationException;
import com.cyecize.summer.areas.routing.models.ActionInvokeResult;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.config.SecurityFilterChain;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.validation.interfaces.BindingResult;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.common.models.RedirectAttributes;
import com.cyecize.summer.constants.RoutingConstants;
import com.cyecize.summer.constants.SecurityConstants;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class RequestProcessorImpl implements RequestProcessor {

    private final SoletLogger soletLogger;

    private final ActionMethodInvokingService methodInvokingService;

    private final ActionMethodResultHandler methodResultHandler;

    private final InterceptorInvokerService interceptorService;

    private final DependencyContainer dependencyContainer;

    private final SecurityFilterChain securityFilterChain;

    public RequestProcessorImpl(SoletLogger soletLogger, ActionMethodInvokingService methodInvokingService,
                                ActionMethodResultHandler methodResultHandler,
                                InterceptorInvokerService interceptorService,
                                DependencyContainer dependencyContainer) {
        this.soletLogger = soletLogger;
        this.methodInvokingService = methodInvokingService;
        this.methodResultHandler = methodResultHandler;
        this.interceptorService = interceptorService;
        this.dependencyContainer = dependencyContainer;
        this.securityFilterChain = dependencyContainer != null
                ? dependencyContainer.getService(SecurityFilterChain.class)
                : null;
    }

    @Override
    public boolean processRequest(HttpSoletRequest request, HttpSoletResponse response) {
        final boolean stateless = this.securityFilterChain != null && this.securityFilterChain.isStateless();
        if (stateless) {
            request.setSession(null);
        }

        final RequestContext requestContext = new RequestContext(request, response);
        RequestContextHolder.setContext(requestContext);

        try {
            final UserDetails initialSessionUser = !stateless ? this.loadSecurityContext(request) : null;

            final AtomicBoolean intercepted = new AtomicBoolean(true);

            try {
                if (this.securityFilterChain != null) {
                    this.securityFilterChain.execute(request, response, (req, res) -> {
                        if (this.interceptorService.preHandle(req, res, this.dependencyContainer)) {
                            if (!this.executeActionMethod(req, res)) {
                                intercepted.set(false);
                            }
                        }
                    });
                } else {
                    if (this.interceptorService.preHandle(request, response, this.dependencyContainer)) {
                        if (!this.executeActionMethod(request, response)) {
                            return false;
                        }
                    }
                }
            } catch (Exception ex) {
                try {
                    this.processException(ex, request, response);
                } catch (Exception exception) {
                    this.whitePageException(response, exception);
                }
            }

            if (!intercepted.get()) {
                return false;
            }

            if (!stateless) {
                this.setSessionAttributes(request, requestContext, initialSessionUser);
            }
            return true;
        } finally {
            RequestContextHolder.clear();
        }
    }

    private UserDetails loadSecurityContext(HttpSoletRequest request) {
        final HttpSession session = request.getSession();
        final UserDetails user = session != null
                ? (UserDetails) session.getAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY)
                : null;
        UserDetailsContextHolder.setUserDetails(user);
        return user;
    }

    private boolean executeActionMethod(HttpSoletRequest request, HttpSoletResponse response) throws Exception {
        final ActionMethod method = this.methodInvokingService.findAction(request);

        if (method == null) {
            return false;
        }

        if (!this.interceptorService.preHandle(request, response, method)) {
            return true;
        }

        final ActionInvokeResult result = this.methodInvokingService.invokeMethod(method, request);

        this.methodResultHandler.handleActionResult(result);
        this.interceptorService.postHandle(request, response, result, this.dependencyContainer.getService(Model.class));
        return true;
    }

    private void processException(Exception ex, HttpSoletRequest request, HttpSoletResponse response) {
        final ActionInvokeResult exResult = this.methodInvokingService.invokeMethod(ex, request);
        if (exResult == null) {
            this.whitePageException(response, ex);
            return;
        }

        this.methodResultHandler.handleActionResult(exResult);
    }

    private void whitePageException(HttpSoletResponse response, Throwable ex) {
        if (ex instanceof ActionInvocationException && ex.getCause() != null) {
            ex = ex.getCause();
        }

        response.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
        response.addHeader("Content-Type", "text/html; charset=UTF-8");

        final boolean showDetails = this.shouldPrintExceptions();
        if (showDetails) {
            final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            try (PrintWriter printWriter = new PrintWriter(outputStream, true, StandardCharsets.UTF_8)) {
                ex.printStackTrace(printWriter);
            }
            final String safeMsg = escapeHtml(ex.getMessage());
            final String safeTrace = escapeHtml(outputStream.toString(StandardCharsets.UTF_8))
                    .replace("\r\n", "<br>")
                    .replace("\n", "<br>");
            response.setContent(String.format("<h1>Uncaught exception \"%s\".</h1><br><pre>%s</pre>", safeMsg, safeTrace));
        } else {
            response.setContent("<h1>500 Internal Server Error</h1>");
        }

        this.soletLogger.printStackTrace(ex);
    }

    private boolean shouldPrintExceptions() {
        try {
            final SoletConfig cfg = this.dependencyContainer.getService(SoletConfig.class);
            if (cfg == null) {
                return true;
            }
            final Object srvCfg = cfg.getAttribute(SoletConstants.SOLET_CONFIG_SERVER_CONFIG_SERVICE_KEY);
            if (srvCfg == null) {
                return true;
            }
            final Method m = srvCfg.getClass().getMethod("getConfigParams");
            @SuppressWarnings("unchecked")
            final Map<String, Object> params = (Map<String, Object>) m.invoke(srvCfg);
            final Object val = params.get("JAVACHE_PRINT_EXCEPTIONS");
            return val == null || Boolean.parseBoolean(val.toString());
        } catch (Exception ignored) {
            return true;
        }
    }

    private static String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private void setSessionAttributes(HttpRequest request, RequestContext requestContext, UserDetails initialSessionUser) {
        final HttpSession session = request.getSession();
        if (session == null || !session.isValid()) {
            return;
        }
        final UserDetails finalUser = this.dependencyContainer.getService(Principal.class).getUser();
        final boolean userChanged = requestContext.isUserDetailsModified() || finalUser != initialSessionUser;
        if (userChanged) {
            session.addAttribute(SecurityConstants.SESSION_USER_DETAILS_KEY, finalUser);
        }

        final Map<String, Object> redirectAttrs = this.dependencyContainer.getService(RedirectAttributes.class).getAttributes();
        if (!redirectAttrs.isEmpty()) {
            session.addAttribute(RoutingConstants.REDIRECT_ATTRIBUTES_SESSION_ID, new java.util.LinkedHashMap<>(redirectAttrs));
        }

        final List<?> errors = this.dependencyContainer.getService(BindingResult.class).getErrors();
        if (!errors.isEmpty()) {
            session.addAttribute(RoutingConstants.BINDING_ERRORS_SESSION_ID, new java.util.ArrayList<>(errors));
        }
    }
}
