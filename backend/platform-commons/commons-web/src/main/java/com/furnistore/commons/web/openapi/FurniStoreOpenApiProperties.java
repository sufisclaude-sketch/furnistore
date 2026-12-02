package com.furnistore.commons.web.openapi;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code furnistore.openapi.*}: title and identity-provider details for each service's spec.
 *
 * @param title       API title shown in Swagger UI
 * @param description API description
 * @param issuerUri   OIDC issuer of the Keycloak realm, used for the OAuth2 security scheme
 */
@ConfigurationProperties("furnistore.openapi")
public record FurniStoreOpenApiProperties(
        @DefaultValue("FurniStore API") String title,
        @DefaultValue("FurniStore multi-tenant platform for furniture stores.") String description,
        @DefaultValue("http://localhost:8180/realms/furnistore") String issuerUri) {
}
