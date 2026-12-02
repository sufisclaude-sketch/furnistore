package com.furnistore.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.Map;

/**
 * {@code furnistore.gateway.*}.
 *
 * @param services base URL of each downstream service, keyed by short name (tenant, catalog, inventory, billing)
 * @param apiDocs  whether the gateway proxies each service's OpenAPI spec for the aggregated Swagger UI.
 *                 Off by default; on only in dev and staging (CLAUDE.md security rule 12).
 */
@ConfigurationProperties("furnistore.gateway")
public record GatewayProperties(Map<String, URI> services, @DefaultValue ApiDocs apiDocs) {

    public record ApiDocs(@DefaultValue("false") boolean enabled) {
    }
}
