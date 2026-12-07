package com.furnistore.gateway.security;

import com.furnistore.commons.security.web.SecurityProblemHandlers;
import com.furnistore.gateway.GatewayProperties;
import io.lettuce.core.RedisClient;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.time.Duration;

/**
 * Gateway security (architecture §7):
 * <ol>
 *   <li><b>Bearer chain</b> — {@code /api/**} with {@code Authorization: Bearer} (mobile app, Swagger
 *       "Authorize"): JWT validated here and again in the service, header passed through, stateless.</li>
 *   <li><b>Browser (BFF) chain</b> — everything else: OAuth2 login with PKCE against Keycloak, tokens
 *       kept in the server-side session (Redis), {@code __Host-} session cookie (HttpOnly, Secure,
 *       SameSite=Strict), SPA CSRF protection, token relay to services, 401 JSON instead of
 *       redirects for API calls, RP-initiated logout.</li>
 * </ol>
 * Both chains apply per-user/per-tenant rate limits and security headers.
 */
@Configuration(proxyBeanMethods = false)
public class GatewaySecurityConfiguration {

    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";
    static final RequestMatcher API = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
    static final RequestMatcher BEARER = GatewaySecurityConfiguration::hasBearerToken;
    /** Swagger UI's "Sign in" (dev and staging): needs a session, then goes back to Swagger UI. */
    public static final String SWAGGER_SIGN_IN = "/swagger-ui/sign-in";

    @Bean
    @Order(1)
    SecurityFilterChain bearerApiChain(HttpSecurity http, RateLimitFilter rateLimitFilter) throws Exception {
        http
                .securityMatcher(new AndRequestMatcher(API, BEARER))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(SecurityProblemHandlers.entryPoint())
                        .accessDeniedHandler(SecurityProblemHandlers.accessDeniedHandler()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                // Bearer tokens are not sent automatically by browsers: no CSRF risk on this chain.
                .csrf(AbstractHttpConfigurer::disable)
                .headers(GatewaySecurityConfiguration::securityHeaders)
                .addFilterAfter(rateLimitFilter, AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain browserChain(HttpSecurity http, ClientRegistrationRepository clientRegistrations,
                                     OAuth2AuthorizedClientRepository authorizedClientRepository,
                                     SessionTokenRelayFilter relayFilter, RateLimitFilter rateLimitFilter,
                                     GatewayProperties properties) throws Exception {
        DefaultOAuth2AuthorizationRequestResolver authorizationRequests =
                new DefaultOAuth2AuthorizationRequestResolver(clientRegistrations, "/oauth2/authorization");
        // PKCE even though the BFF is a confidential client (Keycloak client requires S256).
        authorizationRequests.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());

        OidcClientInitiatedLogoutSuccessHandler logoutSuccess = new OidcClientInitiatedLogoutSuccessHandler(clientRegistrations);
        logoutSuccess.setPostLogoutRedirectUri(properties.postLogoutRedirectUrl());

        // Only the Swagger UI sign-in page is remembered and returned to after login; every other login
        // lands on login-success-url, as before.
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        requestCache.setRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, SWAGGER_SIGN_IN));
        SavedRequestAwareAuthenticationSuccessHandler loginSuccess = new SavedRequestAwareAuthenticationSuccessHandler();
        loginSuccess.setDefaultTargetUrl(properties.loginSuccessUrl());
        loginSuccess.setRequestCache(requestCache);

        http
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                            .requestMatchers("/oauth2/**", "/login/**", "/error").permitAll();
                    if (properties.apiDocs().enabled()) {
                        auth.requestMatchers(HttpMethod.GET, SWAGGER_SIGN_IN).authenticated();
                    }
                    auth.requestMatchers("/api-docs/**", "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html",
                                    "/swagger-ui/**").permitAll()
                            .requestMatchers(API).authenticated()
                            .anyRequest().denyAll();
                })
                .requestCache(cache -> cache.requestCache(requestCache))
                .oauth2Login(login -> login
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(authorizationRequests))
                        .successHandler(loginSuccess))
                .oauth2Client(client -> client.authorizedClientRepository(authorizedClientRepository))
                .logout(logout -> logout.logoutSuccessHandler(logoutSuccess))
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfCookies()))
                .exceptionHandling(exceptions -> exceptions
                        // API calls get 401 problem+json; only page navigations are redirected to login.
                        .defaultAuthenticationEntryPointFor(SecurityProblemHandlers.entryPoint(), API)
                        .accessDeniedHandler(SecurityProblemHandlers.accessDeniedHandler()))
                .headers(GatewaySecurityConfiguration::securityHeaders)
                .addFilterAfter(relayFilter, AuthorizationFilter.class)
                .addFilterAfter(rateLimitFilter, SessionTokenRelayFilter.class);
        return http.build();
    }

    @Bean
    OAuth2AuthorizedClientRepository authorizedClientRepository() {
        // Tokens live in the (Redis-backed) HTTP session, never in the browser.
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository clientRegistrations,
                                                          OAuth2AuthorizedClientRepository authorizedClientRepository) {
        DefaultOAuth2AuthorizedClientManager manager =
                new DefaultOAuth2AuthorizedClientManager(clientRegistrations, authorizedClientRepository);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .authorizationCode()
                .refreshToken(refresh -> refresh.clockSkew(Duration.ofSeconds(30)))
                .build());
        return manager;
    }

    @Bean
    SessionTokenRelayFilter sessionTokenRelayFilter(OAuth2AuthorizedClientManager authorizedClientManager) {
        return new SessionTokenRelayFilter(authorizedClientManager);
    }

    @Bean
    RateLimiter rateLimiter(LettuceConnectionFactory redis, GatewayProperties properties) {
        GatewayProperties.RateLimit limits = properties.rateLimit();
        Duration longest = limits.perUser().period().compareTo(limits.perTenant().period()) >= 0
                ? limits.perUser().period() : limits.perTenant().period();
        return new RedisRateLimiter((RedisClient) redis.getNativeClient(), longest);
    }

    @Bean
    RateLimitFilter rateLimitFilter(RateLimiter rateLimiter, GatewayProperties properties) {
        return new RateLimitFilter(rateLimiter, properties.rateLimit());
    }

    /** Both filters run inside the security chains only, never as extra servlet filters. */
    @Bean
    FilterRegistrationBean<SessionTokenRelayFilter> sessionTokenRelayFilterRegistration(SessionTokenRelayFilter filter) {
        FilterRegistrationBean<SessionTokenRelayFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * SPA CSRF: the token is in a JS-readable {@code XSRF-TOKEN} cookie (Secure, SameSite=Strict) and
     * must be echoed in the {@code X-XSRF-TOKEN} header on every state-changing request.
     */
    static CookieCsrfTokenRepository csrfCookies() {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Strict").path("/"));
        return repository;
    }

    private static void securityHeaders(HeadersConfigurer<HttpSecurity> headers) {
        headers
                .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                .addHeaderWriter((request, response) -> {
                    if (API.matches(request) && !response.containsHeader("Content-Security-Policy")) {
                        new StaticHeadersWriter("Content-Security-Policy", API_CSP).writeHeaders(request, response);
                    }
                });
    }

    private static boolean hasBearerToken(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        return authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7);
    }
}
