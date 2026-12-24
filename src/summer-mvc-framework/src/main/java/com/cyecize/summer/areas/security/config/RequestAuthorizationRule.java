package com.cyecize.summer.areas.security.config;

import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.common.annotations.routing.HttpMethod;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Single ordered HTTP request authorization rule inside {@code AuthorizationFilter}.
 */
public final class RequestAuthorizationRule {

    public enum Decision {
        PERMIT,
        REQUIRE_AUTH,
        DENY
    }

    private final HttpMethod httpMethod;
    private final List<Pattern> pathPatterns;
    private final boolean anyRequest;
    private final Predicate<Principal> authorizationCheck;
    private final boolean permitAll;
    private final boolean denyAll;

    public RequestAuthorizationRule(HttpMethod httpMethod,
                                    List<Pattern> pathPatterns,
                                    boolean anyRequest,
                                    Predicate<Principal> authorizationCheck,
                                    boolean permitAll,
                                    boolean denyAll) {
        this.httpMethod = httpMethod;
        this.pathPatterns = pathPatterns;
        this.anyRequest = anyRequest;
        this.authorizationCheck = authorizationCheck;
        this.permitAll = permitAll;
        this.denyAll = denyAll;
    }

    public boolean matches(String requestMethod, String normalizedPath) {
        if (this.httpMethod != null && !matchesHttpMethod(this.httpMethod, requestMethod)) {
            return false;
        }
        if (this.anyRequest) {
            return true;
        }
        for (Pattern p : this.pathPatterns) {
            if (p.matcher(normalizedPath).matches()) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesHttpMethod(HttpMethod ruleMethod, String requestMethod) {
        if (ruleMethod.name().equalsIgnoreCase(requestMethod)) {
            return true;
        }
        // Summer routing automatically falls back HEAD requests to @GetMapping handlers,
        // so GET-scoped security rules must also govern HEAD requests.
        return ruleMethod == HttpMethod.GET && "HEAD".equalsIgnoreCase(requestMethod);
    }

    public Decision evaluate(Principal principal) {
        if (this.permitAll) {
            return Decision.PERMIT;
        }
        if (this.denyAll) {
            return principal.isUserPresent() ? Decision.DENY : Decision.REQUIRE_AUTH;
        }
        if (!principal.isUserPresent()) {
            return Decision.REQUIRE_AUTH;
        }
        return this.authorizationCheck.test(principal) ? Decision.PERMIT : Decision.DENY;
    }
}
