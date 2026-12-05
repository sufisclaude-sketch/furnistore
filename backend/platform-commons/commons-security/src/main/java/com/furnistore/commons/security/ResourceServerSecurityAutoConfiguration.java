package com.furnistore.commons.security;

import com.furnistore.commons.security.access.AccessSnapshotProvider;
import com.furnistore.commons.security.access.HttpAccessSnapshotProvider;
import com.furnistore.commons.security.web.SecurityProblemHandlers;
import com.furnistore.commons.security.web.TenantContextFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.client.RestClient;

/**
 * Every service is an OAuth2 resource server (CLAUDE.md security rules 1–4, 7):
 * stateless, bearer JWT only, {@code /api/**} authenticated, everything else denied except health,
 * info and (when enabled) API docs. After authentication the {@link TenantContextFilter} binds the
 * caller's tenant, permissions and branch. Method security is on for {@code @authz} checks.
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration",
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration",
        "org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration"
})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(JwtAuthenticationToken.class)
@EnableMethodSecurity
@EnableConfigurationProperties(FurniStoreSecurityProperties.class)
public class ResourceServerSecurityAutoConfiguration {

    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";

    @Bean("authz")
    @ConditionalOnMissingBean
    Authz authz() {
        return new Authz();
    }

    /** Returns the concrete type so {@link AccessEventsAutoConfiguration} can find the evictor. */
    @Bean
    @ConditionalOnMissingBean(AccessSnapshotProvider.class)
    HttpAccessSnapshotProvider accessSnapshotProvider(FurniStoreSecurityProperties properties,
                                                  ObjectProvider<RestClient.Builder> restClientBuilder) {
        return new HttpAccessSnapshotProvider(properties.accessSnapshot(),
                restClientBuilder.getIfAvailable(RestClient::builder));
    }

    @Bean
    TenantContextFilter tenantContextFilter(FurniStoreSecurityProperties properties, AccessSnapshotProvider provider) {
        return new TenantContextFilter(properties, provider);
    }

    /** The filter runs inside the security chain only, not as a second plain servlet filter. */
    @Bean
    FilterRegistrationBean<TenantContextFilter> tenantContextFilterRegistration(TenantContextFilter filter) {
        FilterRegistrationBean<TenantContextFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityProblemHandlers.Advice securityProblemAdvice() {
        return new SecurityProblemHandlers.Advice();
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    SecurityFilterChain furniStoreResourceServerFilterChain(HttpSecurity http, TenantContextFilter tenantContextFilter)
            throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                        .permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(SecurityProblemHandlers.entryPoint())
                        .accessDeniedHandler(SecurityProblemHandlers.accessDeniedHandler()))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(SecurityProblemHandlers.entryPoint())
                        .accessDeniedHandler(SecurityProblemHandlers.accessDeniedHandler()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Bearer tokens only, never cookies: CSRF does not apply to these services.
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                PathPatternRequestMatcher.withDefaults().matcher("/api/**"),
                                new StaticHeadersWriter("Content-Security-Policy", API_CSP))))
                .addFilterAfter(tenantContextFilter, BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
