package de.iot.hub.telemetry.security;

import de.iot.hub.telemetry.config.AccessProperties;
import de.iot.hub.telemetry.service.DeviceKeyService;
import jakarta.servlet.DispatcherType;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Devices and people prove who they are in different ways, so each has its own filter chain:
 * a device sends a key with every reading, a person signs in once and keeps a session.
 * Spring asks the chains in their order and uses the first one that matches the request.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SecurityConfiguration {
    private static final String FLEET_PAGE = "/fleet/index.html";

    @Bean
    @Order(1)
    SecurityFilterChain deviceChain(HttpSecurity http, DeviceKeyService keys, SecurityErrorWriter errors) {
        return http
                .securityMatcher(PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/api/v1/telemetry"))
                .addFilterBefore(new DeviceKeyFilter(keys), AuthorizationFilter.class)
                .authorizeHttpRequests(rules -> rules.anyRequest().hasRole(Device.ROLE))
                // CSRF abuses cookies that a browser sends by itself; nothing sends the key header by itself.
                .csrf(CsrfConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .build();
    }

    /** The public showcase reads only this snapshot, which exists only in the demo profile. */
    @Bean
    @Order(2)
    SecurityFilterChain showcaseChain(HttpSecurity http) {
        return http
                .securityMatcher("/api/v1/demo/snapshot")
                .authorizeHttpRequests(rules -> rules.anyRequest().permitAll())
                .csrf(CsrfConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Spring Security forbids caching by default, but Nginx has to cache this answer for five seconds.
                .headers(headers -> headers.cacheControl(HeadersConfigurer.CacheControlConfig::disable))
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain peopleChain(HttpSecurity http, SecurityErrorWriter errors) {
        return http
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/api/v1/device-keys/**", "/actuator/**").hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.PUT, "/api/v1/temperature-incidents/*/acknowledgement")
                                .hasRole(Role.OPERATOR.name())
                        .requestMatchers(HttpMethod.GET).hasRole(Role.VIEWER.name())
                        // A new endpoint that changes something stays closed until it gets a rule here.
                        .anyRequest().denyAll())
                .formLogin(login -> login.defaultSuccessUrl(FLEET_PAGE, true))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .addFilterAfter(new CsrfCookieFilter(), AuthorizationFilter.class)
                // Signing in always leads to the fleet page, so rejected requests need no session to be remembered in.
                .requestCache(RequestCacheConfigurer::disable)
                // The API answers 401 as JSON; pages redirect to the login form.
                .exceptionHandling(handling -> handling
                        .defaultAuthenticationEntryPointFor(errors, PathPatternRequestMatcher.pathPattern("/api/**"))
                        .accessDeniedHandler(errors))
                .build();
    }

    @Bean
    static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix()
                .role(Role.ADMIN.name()).implies(Role.OPERATOR.name())
                .role(Role.OPERATOR.name()).implies(Role.VIEWER.name())
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService accounts(AccessProperties properties, PasswordEncoder encoder) {
        List<UserDetails> users = properties.getAccounts().entrySet().stream()
                .filter(entry -> !entry.getValue().getPassword().isBlank())
                .map(entry -> User.withUsername(entry.getKey())
                        .password(encoder.encode(entry.getValue().getPassword()))
                        .roles(entry.getValue().getRole().name())
                        .build())
                .toList();
        if (users.isEmpty()) {
            log.warn("No account has a password, so nobody can sign in. See docs/security.md");
        }
        return new InMemoryUserDetailsManager(users);
    }
}
