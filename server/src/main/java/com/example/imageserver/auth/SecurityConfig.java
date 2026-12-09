package com.example.imageserver.auth;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Who may do what:
 * <ul>
 *     <li>Everyone (also anonymous): GET/HEAD on /api/** (except bulk upload progress and the visitor
 *     statistics), the OpenAPI docs and Swagger UI, the auth endpoints (GET /api/auth/me,
 *     POST /api/auth/login, POST /api/auth/logout), POST /api/visits and POST /api/images/{id}/comments
 *     (both with a CSRF token).</li>
 *     <li>Everyone: GET /actuator/health (only {"status":"UP"}; administrators also get the details)
 *     and GET /actuator/info.</li>
 *     <li>Administrators only: every other POST/PUT/PATCH/DELETE under /api/**, GET /api/images/bulk/**,
 *     GET /api/analytics, and the
 *     other actuator endpoints (/actuator/metrics, /actuator/prometheus). Endpoints that are not exposed
 *     (env, beans, ...) give administrators a 404.</li>
 *     <li>Everything else is denied (fail closed): an unknown path or method gets 401 for anonymous
 *     visitors and 403 for logged-in users, instead of reaching a handler.</li>
 * </ul>
 *
 * <p>Two ways to log in:</p>
 * <ul>
 *     <li>Browser (the Vue SPA): POST /api/auth/login; the security context is kept in the HTTP
 *     session (cookie JSESSIONID, HttpOnly, SameSite=Lax) and the session id is changed on login.
 *     Writes need a CSRF token: the server sets the cookie XSRF-TOKEN (readable by JavaScript) and the
 *     SPA sends its value back in the header X-XSRF-TOKEN.</li>
 *     <li>API clients (Postman, curl, Swagger UI): HTTP Basic. Requests with an
 *     {@code Authorization: Basic ...} header do not need a CSRF token, since a browser never adds
 *     that header to a cross-site request by itself.</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

    static final String ADMIN = "ADMIN";
    static final String ADMIN_AUTHORITY = "ROLE_" + ADMIN;

    /** Requests that authenticate with HTTP Basic carry no cookies, so CSRF does not apply to them. */
    private static final RequestMatcher BASIC_AUTH_HEADER = request -> {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        return header != null && header.regionMatches(true, 0, "Basic ", 0, 6);
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ProblemDetailSecurityHandler problems,
                                            SecurityContextRepository securityContextRepository) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        // Error pages rendered by the servlet container for an already-authorized request
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/error").permitAll()
                        // Auth endpoints
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                        // Bulk upload progress is only for the administrator who started it
                        .requestMatchers(HttpMethod.GET, "/api/images/bulk/**").hasRole(ADMIN)
                        .requestMatchers(HttpMethod.HEAD, "/api/images/bulk/**").hasRole(ADMIN)
                        // Visitor statistics are for administrators; recording a visit is public
                        .requestMatchers(HttpMethod.GET, "/api/analytics", "/api/analytics/**").hasRole(ADMIN)
                        .requestMatchers(HttpMethod.POST, "/api/visits").permitAll()
                        // Anyone may comment on an image (deleting comments is for administrators)
                        .requestMatchers(HttpMethod.POST, "/api/images/*/comments").permitAll()
                        // Reading is public
                        .requestMatchers(HttpMethod.GET, "/api/**").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/api/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**",
                                "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Monitoring: health (status only, details for admins) and info are public
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**",
                                "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator", "/actuator/**").hasRole(ADMIN)
                        // Writing is for administrators
                        .requestMatchers(HttpMethod.POST, "/api/**").hasRole(ADMIN)
                        .requestMatchers(HttpMethod.PUT, "/api/**").hasRole(ADMIN)
                        .requestMatchers(HttpMethod.PATCH, "/api/**").hasRole(ADMIN)
                        .requestMatchers(HttpMethod.DELETE, "/api/**").hasRole(ADMIN)
                        .anyRequest().denyAll())
                // Uses the CorsConfigurationSource bean from WebConfig
                .cors(Customizer.withDefaults())
                // Cookie XSRF-TOKEN (not HttpOnly) + header X-XSRF-TOKEN; the raw cookie value is accepted
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers(BASIC_AUTH_HEADER))
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .httpBasic(basic -> basic.authenticationEntryPoint(problems))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(problems).accessDeniedHandler(problems))
                // Login and logout are handled by AuthController (JSON instead of redirects)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // Do not remember the request that caused a 401 (no redirect after login in a REST API)
                .requestCache(cache -> cache.requestCache(new NullRequestCache()));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // bcrypt by default; hashes carry an {id} prefix, so the algorithm can be changed later
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** Used by POST /api/auth/login and by HTTP Basic. */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /**
     * Where the security context lives between requests: the HTTP session (browser login), plus a
     * request attribute for the current request (HTTP Basic, which does not create a session).
     */
    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }

    /** Session fixation protection: a new session id on login. */
    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy() {
        return new ChangeSessionIdAuthenticationStrategy();
    }
}
