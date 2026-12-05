package com.furnistore.tenant.identity.infrastructure;

import com.furnistore.tenant.identity.application.IdentityProviderException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@link IdentityProviderPort} on the Keycloak 26 Admin REST API, authenticated as the
 * {@code tenant-service-admin} service account (client credentials). The account needs the
 * realm-management roles {@code manage-realm} (organizations), {@code manage-users},
 * {@code view-users} and {@code query-users}; see ADR-0002 for why {@code manage-realm} is accepted.
 * Never logs e-mail addresses or tokens.
 */
@Component
@EnableConfigurationProperties(KeycloakAdminProperties.class)
class KeycloakIdentityProvider implements IdentityProviderPort {

    private static final Logger log = LoggerFactory.getLogger(KeycloakIdentityProvider.class);
    private static final Set<String> SECOND_FACTORS = Set.of("otp", "webauthn", "webauthn-passwordless");

    private final KeycloakAdminProperties properties;
    private final RestClient client;
    private volatile @Nullable CachedToken token;

    private record CachedToken(String value, Instant expiresAt) {
    }

    KeycloakIdentityProvider(KeycloakAdminProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        HttpClient http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(properties.timeout());
        this.client = builder.clone().baseUrl(properties.serverUrl().toString()).requestFactory(requestFactory).build();
    }

    @Override
    public String ensureOrganization(UUID tenantId, String alias, String name) {
        return call("create the organization", () -> {
            Optional<String> existing = findOrganization(tenantId);
            if (existing.isPresent()) {
                ensureRedirect(existing.get());
                return existing.get();
            }
            Map<String, Object> organization = new LinkedHashMap<>();
            organization.put("name", name + " (" + alias + ")");
            organization.put("alias", alias);
            organization.put("enabled", true);
            organization.put("description", name);
            // Where accepting an invitation lands: the FurniStore sign-in.
            organization.put("redirectUrl", properties.actionsRedirectUri().toString());
            organization.put("attributes", Map.of("tenant_id", List.of(tenantId.toString())));
            try {
                return idFrom(client.post().uri(admin("/organizations")).headers(this::auth)
                        .contentType(MediaType.APPLICATION_JSON).body(organization)
                        .retrieve().toBodilessEntity());
            } catch (HttpClientErrorException.Conflict e) {
                // Created concurrently by a retry, or the alias belongs to another tenant.
                return findOrganization(tenantId).orElseThrow(() -> e);
            }
        });
    }

    /** Organizations made before invitations existed get the FurniStore sign-in as their redirect. */
    private void ensureRedirect(String organizationId) {
        String redirect = properties.actionsRedirectUri().toString();
        JsonNode organization = client.get().uri(admin("/organizations/{org}"), organizationId).headers(this::auth)
                .retrieve().body(JsonNode.class);
        if (organization instanceof ObjectNode editable && !redirect.equals(editable.path("redirectUrl").asString(""))) {
            editable.put("redirectUrl", redirect);
            client.put().uri(admin("/organizations/{org}"), organizationId).headers(this::auth)
                    .contentType(MediaType.APPLICATION_JSON).body(editable).retrieve().toBodilessEntity();
        }
    }

    @Override
    public Optional<String> findOrganization(UUID tenantId) {
        return call("look up the organization", () -> {
            JsonNode found = client.get()
                    .uri(uri -> uri.path(admin("/organizations")).queryParam("q", "tenant_id:" + tenantId)
                            .queryParam("briefRepresentation", "false").build())
                    .headers(this::auth).retrieve().body(JsonNode.class);
            if (found != null) {
                for (JsonNode organization : found) {
                    JsonNode ids = organization.path("attributes").path("tenant_id");
                    for (JsonNode id : ids) {
                        if (tenantId.toString().equals(id.asString())) {
                            return Optional.of(organization.path("id").asString());
                        }
                    }
                }
            }
            return Optional.empty();
        });
    }

    @Override
    public IdentityUser ensureUser(NewIdentityUser user) {
        return call("create the user", () -> {
            Optional<UUID> existing = findUserIdByEmail(user.email());
            if (existing.isPresent()) {
                return new IdentityUser(existing.get(), false);
            }
            Map<String, Object> representation = new LinkedHashMap<>();
            representation.put("username", user.email());
            representation.put("email", user.email());
            representation.put("firstName", user.firstName());
            representation.put("lastName", user.lastName());
            representation.put("enabled", true);
            representation.put("emailVerified", false);
            representation.put("requiredActions", user.requiredActions().stream().map(Enum::name).sorted().toList());
            try {
                String id = idFrom(client.post().uri(admin("/users")).headers(this::auth)
                        .contentType(MediaType.APPLICATION_JSON).body(representation).retrieve().toBodilessEntity());
                return new IdentityUser(UUID.fromString(id), true);
            } catch (HttpClientErrorException.Conflict e) {
                return new IdentityUser(findUserIdByEmail(user.email()).orElseThrow(() -> e), false);
            }
        });
    }

    @Override
    public Optional<IdentityUserProfile> findUser(UUID userId) {
        return call("read the user", () -> {
            try {
                JsonNode user = client.get().uri(admin("/users/{id}"), userId).headers(this::auth)
                        .retrieve().body(JsonNode.class);
                if (user == null) {
                    return Optional.empty();
                }
                return Optional.of(new IdentityUserProfile(userId, user.path("email").asString(""),
                        user.path("firstName").asString(""), user.path("lastName").asString(""),
                        user.path("enabled").asBoolean(false), user.path("emailVerified").asBoolean(false)));
            } catch (HttpClientErrorException.NotFound e) {
                return Optional.empty();
            }
        });
    }

    @Override
    public void addMember(String organizationId, UUID userId) {
        call("add the user to the organization", () -> {
            try {
                client.post().uri(admin("/organizations/{org}/members"), organizationId).headers(this::auth)
                        .contentType(MediaType.APPLICATION_JSON).body("\"" + userId + "\"")
                        .retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.Conflict e) {
                log.debug("User already member of organization {}", organizationId);
            }
            return null;
        });
    }

    @Override
    public void removeMember(String organizationId, UUID userId) {
        call("remove the user from the organization", () -> {
            try {
                client.delete().uri(admin("/organizations/{org}/members/{user}"), organizationId, userId)
                        .headers(this::auth).retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.NotFound e) {
                log.debug("User was not a member of organization {}", organizationId);
            }
            return null;
        });
    }

    @Override
    public boolean isMember(String organizationId, UUID userId) {
        return call("check the organization membership", () -> {
            try {
                client.get().uri(admin("/organizations/{org}/members/{user}"), organizationId, userId)
                        .headers(this::auth).retrieve().toBodilessEntity();
                return true;
            } catch (HttpClientErrorException.NotFound e) {
                return false;
            }
        });
    }

    /**
     * Keycloak keeps one invitation per e-mail: a second {@code invite-existing-user} answers 409 (and
     * may still send a mail), so a pending invitation is resent instead. Resending replaces it with a
     * new one; the previous link stops working.
     */
    @Override
    public void inviteToOrganization(String organizationId, UUID userId) {
        call("invite the user to the organization", () -> {
            boolean resent = false;
            for (JsonNode invitation : invitations(organizationId, userId)) {
                String id = invitation.path("id").asString();
                if (!resent && "PENDING".equals(invitation.path("status").asString())) {
                    client.post().uri(admin("/organizations/{org}/invitations/{id}/resend"), organizationId, id)
                            .headers(this::auth).retrieve().toBodilessEntity();
                    resent = true;
                } else {
                    deleteInvitation(organizationId, id); // expired, or a stray duplicate
                }
            }
            if (!resent) {
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("id", userId.toString());
                client.post().uri(admin("/organizations/{org}/members/invite-existing-user"), organizationId)
                        .headers(this::auth).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                        .retrieve().toBodilessEntity();
            }
            return null;
        });
    }

    @Override
    public void cancelInvitation(String organizationId, UUID userId) {
        call("withdraw the invitation", () -> {
            for (JsonNode invitation : invitations(organizationId, userId)) {
                deleteInvitation(organizationId, invitation.path("id").asString());
            }
            return null;
        });
    }

    private List<JsonNode> invitations(String organizationId, UUID userId) {
        JsonNode user = client.get().uri(admin("/users/{id}"), userId).headers(this::auth).retrieve().body(JsonNode.class);
        String email = user == null ? "" : user.path("email").asString("");
        if (email.isEmpty()) {
            return List.of();
        }
        JsonNode found = client.get()
                .uri(uri -> uri.path(admin("/organizations/{org}/invitations")).queryParam("email", email).build(organizationId))
                .headers(this::auth).retrieve().body(JsonNode.class);
        List<JsonNode> result = new ArrayList<>();
        if (found != null) {
            found.forEach(result::add);
        }
        return result;
    }

    private void deleteInvitation(String organizationId, String invitationId) {
        try {
            client.delete().uri(admin("/organizations/{org}/invitations/{id}"), organizationId, invitationId)
                    .headers(this::auth).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            log.debug("Invitation already gone from organization {}", organizationId);
        }
    }

    @Override
    public boolean hasSecondFactor(UUID userId) {
        return call("read the user's credentials", () -> {
            JsonNode credentials = client.get().uri(admin("/users/{id}/credentials"), userId).headers(this::auth)
                    .retrieve().body(JsonNode.class);
            if (credentials != null) {
                for (JsonNode credential : credentials) {
                    if (SECOND_FACTORS.contains(credential.path("type").asString())) {
                        return true;
                    }
                }
            }
            return false;
        });
    }

    @Override
    public void requireActions(UUID userId, Set<RequiredAction> actions) {
        call("update the user's required actions", () -> {
            JsonNode user = client.get().uri(admin("/users/{id}"), userId).headers(this::auth)
                    .retrieve().body(JsonNode.class);
            Set<String> merged = new LinkedHashSet<>();
            if (user != null) {
                user.path("requiredActions").forEach(action -> merged.add(action.asString()));
            }
            actions.forEach(action -> merged.add(action.name()));
            client.put().uri(admin("/users/{id}"), userId).headers(this::auth)
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of("requiredActions", List.copyOf(merged)))
                    .retrieve().toBodilessEntity();
            return null;
        });
    }

    @Override
    public void sendSetupEmail(UUID userId, Set<RequiredAction> actions) {
        call("send the account set-up e-mail", () -> {
            client.put()
                    .uri(uri -> uri.path(admin("/users/{id}/execute-actions-email"))
                            .queryParam("client_id", properties.actionsClientId())
                            .queryParam("redirect_uri", properties.actionsRedirectUri().toString())
                            .queryParam("lifespan", properties.actionsLifespan().toSeconds())
                            .build(userId))
                    .headers(this::auth).contentType(MediaType.APPLICATION_JSON)
                    .body(actions.stream().map(Enum::name).sorted().toList())
                    .retrieve().toBodilessEntity();
            return null;
        });
    }

    private Optional<UUID> findUserIdByEmail(String email) {
        JsonNode users = client.get()
                .uri(uri -> uri.path(admin("/users")).queryParam("email", email).queryParam("exact", "true").build())
                .headers(this::auth).retrieve().body(JsonNode.class);
        if (users != null) {
            for (JsonNode user : users) {
                if (email.equalsIgnoreCase(user.path("email").asString())) {
                    return Optional.of(UUID.fromString(user.path("id").asString()));
                }
            }
        }
        return Optional.empty();
    }

    private void auth(HttpHeaders headers) {
        headers.setBearerAuth(accessToken());
    }

    private String accessToken() {
        CachedToken current = token;
        if (current != null && current.expiresAt().isAfter(Instant.now().plusSeconds(30))) {
            return current.value();
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        JsonNode response = client.post().uri("/realms/{realm}/protocol/openid-connect/token", properties.realm())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
        if (response == null || !response.hasNonNull("access_token")) {
            throw new IllegalStateException("No access token from Keycloak");
        }
        CachedToken fresh = new CachedToken(response.path("access_token").asString(),
                Instant.now().plusSeconds(response.path("expires_in").asLong(60)));
        token = fresh;
        return fresh.value();
    }

    private String admin(String path) {
        return "/admin/realms/" + properties.realm() + path;
    }

    private static String idFrom(ResponseEntity<Void> created) {
        URI location = created.getHeaders().getLocation();
        if (location == null) {
            throw new IllegalStateException("Keycloak did not return the new resource's location");
        }
        String path = location.getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private <T> T call(String operation, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientException | IllegalStateException e) {
            log.warn("Keycloak could not {}: {}", operation, e.getClass().getSimpleName());
            throw new IdentityProviderException(operation, e);
        }
    }
}
