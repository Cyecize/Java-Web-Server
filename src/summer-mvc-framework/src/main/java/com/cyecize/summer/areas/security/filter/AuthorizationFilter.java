package com.cyecize.summer.areas.security.filter;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.config.AccessDeniedHandler;
import com.cyecize.summer.areas.security.config.AntPathMatcher;
import com.cyecize.summer.areas.security.config.AuthenticationEntryPoint;
import com.cyecize.summer.areas.security.config.RequestAuthorizationRule;
import com.cyecize.summer.areas.security.models.Principal;

import java.util.List;

/**
 * Terminal authorization filter evaluating ordered {@link RequestAuthorizationRule}s
 * (first matching rule wins).
 */
public class AuthorizationFilter implements SecurityFilter {

    private final List<RequestAuthorizationRule> rules;
    private final Principal principal;
    private final AuthenticationEntryPoint entryPoint;
    private final AccessDeniedHandler accessDeniedHandler;

    public AuthorizationFilter(List<RequestAuthorizationRule> rules,
                               Principal principal,
                               AuthenticationEntryPoint entryPoint,
                               AccessDeniedHandler accessDeniedHandler) {
        this.rules = rules;
        this.principal = principal;
        this.entryPoint = entryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Override
    public void doFilter(HttpSoletRequest request, HttpSoletResponse response, SecurityFilterChainContext chain)
            throws Exception {
        final String method = request.getMethod();
        final String path = AntPathMatcher.normalizePath(request.getRelativeRequestURL());

        for (RequestAuthorizationRule rule : this.rules) {
            if (!rule.matches(method, path)) {
                continue;
            }
            final RequestAuthorizationRule.Decision decision = rule.evaluate(this.principal);
            if (decision == RequestAuthorizationRule.Decision.PERMIT) {
                chain.doFilter(request, response);
                return;
            }
            if (decision == RequestAuthorizationRule.Decision.REQUIRE_AUTH) {
                this.entryPoint.commence(request, response);
                return;
            }
            this.accessDeniedHandler.handle(request, response);
            return;
        }

        // Default when no rule matched: permit (mirrors explicit .anyRequest() builder design)
        chain.doFilter(request, response);
    }
}
