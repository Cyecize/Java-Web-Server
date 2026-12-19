package com.cyecize.summer.areas.security.config;

import com.cyecize.http.HttpStatus;
import com.cyecize.summer.areas.security.crypto.PasswordEncoder;
import com.cyecize.summer.areas.security.filter.AuthorizationFilter;
import com.cyecize.summer.areas.security.filter.CorsSecurityFilter;
import com.cyecize.summer.areas.security.filter.CsrfSecurityFilter;
import com.cyecize.summer.areas.security.filter.HttpBasicAuthenticationFilter;
import com.cyecize.summer.areas.security.filter.LogoutSecurityFilter;
import com.cyecize.summer.areas.security.filter.SecurityFilter;
import com.cyecize.summer.areas.security.filter.SecurityHeadersFilter;
import com.cyecize.summer.areas.security.interfaces.UserDetailsService;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.routing.HttpMethod;
import com.cyecize.summer.common.enums.ServiceLifeSpan;
import com.cyecize.summer.constants.IocConstants;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Fluent Spring-inspired security DSL for constructing a {@link SecurityFilterChain}.
 * Inject directly into a {@code @Bean public SecurityFilterChain securityFilterChain(HttpSecurity http)} method.
 */
@Component(lifespan = ServiceLifeSpan.PROTOTYPE)
public class HttpSecurity {

    private final Principal principal;

    private SessionCreationPolicy sessionCreationPolicy = SessionCreationPolicy.IF_REQUIRED;
    private CorsConfiguration corsConfiguration;
    private final CsrfConfiguration csrfConfiguration = new CsrfConfiguration();
    private final SecurityHeadersConfiguration headersConfiguration = new SecurityHeadersConfiguration();
    private final LogoutConfiguration logoutConfiguration = new LogoutConfiguration();
    private UserDetailsService httpBasicUserDetailsService;
    private PasswordEncoder httpBasicPasswordEncoder;

    private final List<RequestAuthorizationRule> authorizationRules = new ArrayList<>();
    private final List<CustomFilterRegistration> customFilters = new ArrayList<>();

    private AuthenticationEntryPoint authenticationEntryPoint = (req, res) -> {
        res.setStatusCode(HttpStatus.UNAUTHORIZED);
        res.addHeader("Content-Type", "text/plain; charset=UTF-8");
        res.setContent("401 Unauthorized");
    };

    private AccessDeniedHandler accessDeniedHandler = (req, res) -> {
        res.setStatusCode(HttpStatus.FORBIDDEN);
        res.addHeader("Content-Type", "text/plain; charset=UTF-8");
        res.setContent("403 Forbidden");
    };

    @Autowired
    public HttpSecurity(Principal principal) {
        this.principal = principal;
        // Always protect META-INF and application.properties from public static exposure by default
        this.authorizationRules.add(new RequestAuthorizationRule(
                null,
                List.of(AntPathMatcher.compile("/META-INF/**"), AntPathMatcher.compile("/" + IocConstants.PROPERTIES_FILE_NAME)),
                false,
                p -> false,
                false,
                true
        ));
    }

    public HttpSecurity sessionCreationPolicy(SessionCreationPolicy policy) {
        this.sessionCreationPolicy = Objects.requireNonNull(policy, "SessionCreationPolicy must not be null.");
        return this;
    }

    public HttpSecurity cors(Consumer<CorsConfiguration> customizer) {
        if (this.corsConfiguration == null) {
            this.corsConfiguration = new CorsConfiguration();
        }
        customizer.accept(this.corsConfiguration);
        return this;
    }

    public HttpSecurity csrf(Consumer<CsrfConfiguration> customizer) {
        customizer.accept(this.csrfConfiguration);
        return this;
    }

    public HttpSecurity headers(Consumer<SecurityHeadersConfiguration> customizer) {
        customizer.accept(this.headersConfiguration);
        return this;
    }

    public HttpSecurity logout(Consumer<LogoutConfiguration> customizer) {
        customizer.accept(this.logoutConfiguration);
        return this;
    }

    public HttpSecurity httpBasic(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        this.httpBasicUserDetailsService = Objects.requireNonNull(userDetailsService);
        this.httpBasicPasswordEncoder = Objects.requireNonNull(passwordEncoder);
        return this;
    }

    public HttpSecurity formLoginRedirect(String loginUrl) {
        this.authenticationEntryPoint = (req, res) -> {
            final String ctx = req.getContextPath() != null ? req.getContextPath() : "";
            res.sendRedirect(loginUrl.startsWith("http") ? loginUrl : (ctx + loginUrl));
        };
        return this;
    }

    public HttpSecurity addFilter(SecurityFilter filter) {
        return this.addFilterBefore(filter, AuthorizationFilter.class);
    }

    public HttpSecurity addFilterBefore(SecurityFilter filter, Class<? extends SecurityFilter> beforeFilter) {
        Objects.requireNonNull(filter, "SecurityFilter must not be null.");
        this.customFilters.add(new CustomFilterRegistration(filter, beforeFilter, true));
        return this;
    }

    public HttpSecurity addFilterAfter(SecurityFilter filter, Class<? extends SecurityFilter> afterFilter) {
        Objects.requireNonNull(filter, "SecurityFilter must not be null.");
        this.customFilters.add(new CustomFilterRegistration(filter, afterFilter, false));
        return this;
    }

    public HttpSecurity authorizeHttpRequests(Consumer<AuthorizeHttpRequestsBuilder> customizer) {
        final AuthorizeHttpRequestsBuilder builder = new AuthorizeHttpRequestsBuilder(this.authorizationRules);
        customizer.accept(builder);
        return this;
    }

    public HttpSecurity exceptionHandling(Consumer<ExceptionHandlingBuilder> customizer) {
        final ExceptionHandlingBuilder builder = new ExceptionHandlingBuilder();
        customizer.accept(builder);
        if (builder.entryPoint != null) {
            this.authenticationEntryPoint = builder.entryPoint;
        }
        if (builder.deniedHandler != null) {
            this.accessDeniedHandler = builder.deniedHandler;
        }
        return this;
    }

    public SecurityFilterChain build() {
        final List<SecurityFilter> chain = new ArrayList<>();
        chain.add(new SecurityHeadersFilter(this.headersConfiguration));
        if (this.corsConfiguration != null) {
            chain.add(new CorsSecurityFilter(this.corsConfiguration));
        }
        if (this.csrfConfiguration.isEnabled()) {
            chain.add(new CsrfSecurityFilter(this.csrfConfiguration));
        }
        if (this.logoutConfiguration.isEnabled()) {
            chain.add(new LogoutSecurityFilter(this.logoutConfiguration, this.principal));
        }
        if (this.httpBasicUserDetailsService != null && this.httpBasicPasswordEncoder != null) {
            chain.add(new HttpBasicAuthenticationFilter(this.httpBasicUserDetailsService, this.httpBasicPasswordEncoder));
        }
        chain.add(new AuthorizationFilter(
                List.copyOf(this.authorizationRules),
                this.principal,
                this.authenticationEntryPoint,
                this.accessDeniedHandler
        ));

        for (CustomFilterRegistration reg : this.customFilters) {
            int targetIdx = -1;
            if (reg.anchorClass != null) {
                for (int i = 0; i < chain.size(); i++) {
                    if (reg.anchorClass.isAssignableFrom(chain.get(i).getClass())) {
                        targetIdx = i;
                        break;
                    }
                }
            }
            if (targetIdx < 0) {
                // Default right before AuthorizationFilter
                chain.add(Math.max(0, chain.size() - 1), reg.filter);
            } else {
                chain.add(reg.before ? targetIdx : targetIdx + 1, reg.filter);
            }
        }

        return new SecurityFilterChain(
                chain,
                this.sessionCreationPolicy,
                this.authenticationEntryPoint,
                this.accessDeniedHandler
        );
    }

    private record CustomFilterRegistration(SecurityFilter filter,
                                            Class<? extends SecurityFilter> anchorClass,
                                            boolean before) {
    }

    public static final class ExceptionHandlingBuilder {
        private AuthenticationEntryPoint entryPoint;
        private AccessDeniedHandler deniedHandler;

        public ExceptionHandlingBuilder authenticationEntryPoint(AuthenticationEntryPoint entryPoint) {
            this.entryPoint = entryPoint;
            return this;
        }

        public ExceptionHandlingBuilder accessDeniedHandler(AccessDeniedHandler accessDeniedHandler) {
            this.deniedHandler = accessDeniedHandler;
            return this;
        }
    }

    public static final class AuthorizeHttpRequestsBuilder {
        private final List<RequestAuthorizationRule> rules;

        private AuthorizeHttpRequestsBuilder(List<RequestAuthorizationRule> rules) {
            this.rules = rules;
        }

        public AuthorizedUrl requestMatchers(String... antPatterns) {
            return new AuthorizedUrl(this, null, antPatterns, false);
        }

        public AuthorizedUrl requestMatchers(HttpMethod method, String... antPatterns) {
            return new AuthorizedUrl(this, method, antPatterns, false);
        }

        public AuthorizedUrl anyRequest() {
            return new AuthorizedUrl(this, null, new String[0], true);
        }
    }

    public static final class AuthorizedUrl {
        private final AuthorizeHttpRequestsBuilder parent;
        private final HttpMethod method;
        private final List<Pattern> patterns;
        private final boolean anyRequest;

        private AuthorizedUrl(AuthorizeHttpRequestsBuilder parent, HttpMethod method, String[] antPatterns, boolean anyRequest) {
            this.parent = parent;
            this.method = method;
            this.patterns = Arrays.stream(antPatterns).map(AntPathMatcher::compile).toList();
            this.anyRequest = anyRequest;
        }

        public AuthorizeHttpRequestsBuilder permitAll() {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, p -> true, true, false));
            return this.parent;
        }

        public AuthorizeHttpRequestsBuilder denyAll() {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, p -> false, false, true));
            return this.parent;
        }

        public AuthorizeHttpRequestsBuilder authenticated() {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, Principal::isUserPresent, false, false));
            return this.parent;
        }

        public AuthorizeHttpRequestsBuilder hasRole(String role) {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, p -> p.hasRole(role), false, false));
            return this.parent;
        }

        public AuthorizeHttpRequestsBuilder hasAnyRole(String... roles) {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, p -> p.hasAnyRole(roles), false, false));
            return this.parent;
        }

        public AuthorizeHttpRequestsBuilder hasAuthority(String authority) {
            this.parent.rules.add(new RequestAuthorizationRule(this.method, this.patterns, this.anyRequest, p -> p.hasAuthority(authority), false, false));
            return this.parent;
        }
    }
}
