package com.cyecize.summer.security14.stateless;

import com.cyecize.http.HttpStatus;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.annotations.AuthenticationPrincipal;
import com.cyecize.summer.areas.security.annotations.PreAuthorize;
import com.cyecize.summer.areas.security.config.HttpSecurity;
import com.cyecize.summer.areas.security.config.SecurityFilterChain;
import com.cyecize.summer.areas.security.config.SessionCreationPolicy;
import com.cyecize.summer.areas.security.exceptions.UnauthorizedException;
import com.cyecize.summer.areas.security.filter.AuthorizationFilter;
import com.cyecize.summer.areas.security.filter.SecurityFilter;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Bean;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.Service;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.HttpMethod;
import com.cyecize.summer.common.models.ResponseEntity;

import java.util.Collection;
import java.util.List;

public class StatelessSecurityApp {

    public record SimpleRole(String authority) implements GrantedAuthority {
        @Override
        public String getAuthority() {
            return this.authority;
        }
    }

    public record ApiUser(String username, String password, List<GrantedAuthority> roles) implements UserDetails {
        @Override
        public String getUsername() {
            return this.username;
        }

        @Override
        public String getPassword() {
            return this.password;
        }

        @Override
        public Collection<GrantedAuthority> getAuthorities() {
            return this.roles;
        }
    }

    // Registered selectively in StatelessSolet.configureIoC so it does not affect other test solets on the shared test classpath.
    public static class StatelessSecurityConfig {
        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http) {
            final SecurityFilter bearerTokenFilter = (req, res, chain) -> {
                final String auth = req.getHeader("Authorization");
                if ("Bearer user-token".equals(auth)) {
                    UserDetailsContextHolder.setUserDetails(
                            new ApiUser("alice", "", List.of(new SimpleRole("ROLE_USER"))));
                } else if ("Bearer admin-token".equals(auth)) {
                    UserDetailsContextHolder.setUserDetails(
                            new ApiUser("boss", "", List.of(new SimpleRole("ROLE_ADMIN"))));
                }
                chain.doFilter(req, res);
            };

            return http
                    .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                    .cors(cors -> cors
                            .allowedOrigins("https://frontend.example")
                            .allowedMethods("GET", "POST", "OPTIONS")
                            .allowedHeaders("Authorization", "Content-Type")
                            .allowCredentials(true))
                    .addFilterBefore(bearerTokenFilter, AuthorizationFilter.class)
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/sec14-stateless/public").permitAll()
                            .requestMatchers(HttpMethod.GET, "/sec14-get-only-admin").hasRole("ADMIN")
                            .requestMatchers("/protected-static/**").hasRole("ADMIN")
                            .requestMatchers("/sec14-stateless/**").authenticated()
                            .anyRequest().permitAll())
                    .exceptionHandling(ex -> ex
                            .authenticationEntryPoint((req, res) -> {
                                res.setStatusCode(HttpStatus.UNAUTHORIZED);
                                res.addHeader("Content-Type", "application/json");
                                res.setContent("{\"error\":\"custom-401\"}");
                            })
                            .accessDeniedHandler((req, res) -> {
                                res.setStatusCode(HttpStatus.FORBIDDEN);
                                res.addHeader("Content-Type", "application/json");
                                res.setContent("{\"error\":\"custom-403\"}");
                            }))
                    .build();
        }
    }

    @Service
    public static class ProtectedDomainService {
        @PreAuthorize(roles = {"ADMIN"})
        public String adminSecretComputation() {
            return "DOMAIN-ADMIN-SECRET";
        }
    }

    @RestController
    public static class StatelessController {
        private final ProtectedDomainService domainService;

        @Autowired
        public StatelessController(ProtectedDomainService domainService) {
            this.domainService = domainService;
        }

        @GetMapping("/sec14-stateless/public")
        public String publicEndpoint() {
            return "public-ok";
        }

        @GetMapping("/sec14-stateless/me")
        public String me(@AuthenticationPrincipal ApiUser user) {
            return user != null ? ("me:" + user.username()) : "me:anon";
        }

        @GetMapping("/sec14-stateless/service-secret")
        public String callService() {
            return this.domainService.adminSecretComputation();
        }

        @GetMapping("/sec14-get-only-admin")
        public String getOnlyAdmin() {
            return "GET-ONLY-ADMIN-OK";
        }

        @ExceptionListener(UnauthorizedException.class)
        public ResponseEntity<String> handleUnauth(UnauthorizedException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("SERVICE-DENIED:" + ex.getMessage());
        }
    }

    @WebSolet("/*")
    public static class StatelessSolet extends DispatcherSolet {
        @Override
        protected void configureIoC(com.cyecize.ioc.config.MagicConfiguration configuration) {
            configuration.scanning().addAdditionalClassesForScanning(
                    java.util.Map.of(StatelessSecurityConfig.class, Component.class));
        }
    }
}
