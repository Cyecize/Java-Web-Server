package com.cyecize.summer.security14.stateful;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.DispatcherSolet;
import com.cyecize.summer.areas.security.annotations.AuthenticationPrincipal;
import com.cyecize.summer.areas.security.config.HttpSecurity;
import com.cyecize.summer.areas.security.config.SecurityFilterChain;
import com.cyecize.summer.areas.security.config.SessionCreationPolicy;
import com.cyecize.summer.areas.security.crypto.BCryptPasswordEncoder;
import com.cyecize.summer.areas.security.crypto.PasswordEncoder;
import com.cyecize.summer.areas.security.interfaces.GrantedAuthority;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.security.interfaces.UserDetailsService;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.common.annotations.Autowired;
import com.cyecize.summer.common.annotations.Bean;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.HttpMethod;
import com.cyecize.summer.common.annotations.routing.PostMapping;

import java.util.Collection;
import java.util.List;

public class StatefulSecurityApp {

    public record SimpleRole(String authority) implements GrantedAuthority {
        @Override
        public String getAuthority() {
            return this.authority;
        }
    }

    public record AppUser(String username, String password, List<GrantedAuthority> roles) implements UserDetails {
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

    // Registered selectively in StatefulSolet.configureIoC so it does not affect other test solets on the shared test classpath.
    public static class StatefulSecurityConfig {

        @Bean
        public PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder(4);
        }

        @Bean
        public UserDetailsService userDetailsService(PasswordEncoder encoder) {
            final String adminHash = encoder.encode("s3cr3t");
            return username -> "admin".equals(username)
                    ? new AppUser("admin", adminHash, List.of(new SimpleRole("ROLE_ADMIN")))
                    : null;
        }

        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                       UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
            return http
                    .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                    .httpBasic(userDetailsService, passwordEncoder)
                    .csrf(csrf -> csrf.enable().ignoringRequestMatchers("/sec14-stateful/session-login", "/sec14-stateful/seed-session"))
                    .logout(logout -> logout
                            .logoutUrl("/sec14-stateful/logout")
                            .method(HttpMethod.POST)
                            .logoutSuccessUrl("/sec14-stateful/public"))
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/sec14-stateful/public", "/sec14-stateful/session-login", "/sec14-stateful/seed-session").permitAll()
                            .requestMatchers("/sec14-stateful/**").authenticated())
                    .build();
        }
    }

    @RestController
    public static class StatefulController {
        private final Principal principal;

        @Autowired
        public StatefulController(Principal principal) {
            this.principal = principal;
        }

        @GetMapping("/sec14-stateful/public")
        public String publicEndpoint() {
            return "public-ok";
        }

        @GetMapping("/sec14-stateful/me")
        public String me(@AuthenticationPrincipal UserDetails user) {
            return user != null ? ("me:" + user.getUsername()) : "me:anon";
        }

        @PostMapping("/sec14-stateful/seed-session")
        public String seedSession(HttpSoletRequest request) {
            request.getSession().addAttribute("preLoginMarker", "anon-session");
            return "seeded:" + request.getSession().getId();
        }

        @PostMapping("/sec14-stateful/session-login")
        public String sessionLogin(HttpSoletRequest request) {
            this.principal.login(new AppUser("statefulUser", "", List.of(new SimpleRole("ROLE_USER"))), request);
            return "logged-in:" + request.getSession().getId();
        }

        @PostMapping("/sec14-stateful/state-change")
        public String stateChange() {
            return "mutated";
        }
    }

    @WebSolet("/*")
    public static class StatefulSolet extends DispatcherSolet {
        @Override
        protected void configureIoC(com.cyecize.ioc.config.MagicConfiguration configuration) {
            configuration.scanning().addAdditionalClassesForScanning(
                    java.util.Map.of(StatefulSecurityConfig.class, Component.class));
        }
    }
}
