package com.furnistore.tenant.identity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

/**
 * {@code furnistore.identity.keycloak.*}: how tenant-service reaches the Keycloak Admin REST API.
 *
 * @param serverUrl          Keycloak base URL (no realm path)
 * @param realm              the FurniStore realm
 * @param clientId           service-account client with realm-management roles
 * @param clientSecret       its secret (environment / Kubernetes Secret, never in Git)
 * @param actionsClientId    client whose login page users land on after the setup e-mail
 * @param actionsRedirectUri where they go after completing the setup (must be a redirect URI of that client)
 * @param actionsLifespan    how long setup links stay valid
 * @param timeout            connect and read timeout per call
 */
@ConfigurationProperties("furnistore.identity.keycloak")
public record KeycloakAdminProperties(
        @DefaultValue("http://localhost:8180") URI serverUrl,
        @DefaultValue("furnistore") String realm,
        @DefaultValue("tenant-service-admin") String clientId,
        @DefaultValue("") String clientSecret,
        @DefaultValue("furnistore-bff") String actionsClientId,
        @DefaultValue("http://localhost:8080/oauth2/authorization/keycloak") URI actionsRedirectUri,
        @DefaultValue("72h") Duration actionsLifespan,
        @DefaultValue("5s") Duration timeout) {
}
