package com.furnistore.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/**
 * {@code furnistore.gateway.*}.
 *
 * @param services              base URL of each downstream service, keyed by short name
 * @param apiDocs               whether the gateway proxies each service's OpenAPI spec (dev/staging only)
 * @param loginSuccessUrl       where the browser lands after signing in (the web app)
 * @param postLogoutRedirectUrl where Keycloak sends the browser after signing out
 * @param rateLimit             per-user and per-tenant request limits for {@code /api/**}
 */
@ConfigurationProperties("furnistore.gateway")
public record GatewayProperties(
        Map<String, URI> services,
        @DefaultValue ApiDocs apiDocs,
        @DefaultValue("/") String loginSuccessUrl,
        @DefaultValue("{baseUrl}") String postLogoutRedirectUrl,
        @DefaultValue RateLimit rateLimit) {

    public record ApiDocs(@DefaultValue("false") boolean enabled) {
    }

    /**
     * Token buckets in Redis, shared by all gateway instances. A request must fit both the caller's
     * own bucket and their tenant's bucket.
     */
    public record RateLimit(
            @DefaultValue("true") boolean enabled,
            @DefaultValue Limit perUser,
            @DefaultValue("3000") long perTenantCapacity,
            @DefaultValue("1m") Duration perTenantPeriod) {

        /** {@code capacity} requests per {@code period}, refilled continuously. */
        public record Limit(@DefaultValue("300") long capacity, @DefaultValue("1m") Duration period) {
        }

        public Limit perTenant() {
            return new Limit(perTenantCapacity, perTenantPeriod);
        }
    }
}
