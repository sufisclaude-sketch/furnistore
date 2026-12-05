package com.furnistore.commons.security;

import com.furnistore.commons.test.TestImages;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract between the real Keycloak realm (infra/docker-compose/keycloak/realm-furnistore.json) and
 * {@link IdentityClaims}: a token issued by Keycloak 26.8 for the demo user must carry exactly the
 * organization, tenant and amr claims the services rely on. Breaks if the realm or the parser drift.
 */
@Testcontainers
class KeycloakTokenContractIT {

    static final Path REALM = Path.of(System.getProperty("user.dir"))
            .resolve("../../../infra/docker-compose/keycloak/realm-furnistore.json").normalize();
    static final UUID DEMO_TENANT = UUID.fromString("0193a0c0-0000-7000-8000-000000000001");
    static final UUID DEMO_USER = UUID.fromString("0193a0c0-0000-7000-8000-0000000000aa");
    static final String DEMO_PASSWORD = "Fs9-Demo-Contract-Test-1";
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Container
    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>(TestImages.KEYCLOAK)
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withEnv("KC_BFF_CLIENT_SECRET", "contract-bff-secret")
            .withEnv("KC_TENANT_ADMIN_CLIENT_SECRET", "contract-admin-secret")
            .withEnv("KC_DEV_PLATFORM_ADMIN_PASSWORD", "Fs9-Platform-Contract-Test-1")
            .withEnv("KC_DEV_DEMO_PASSWORD", DEMO_PASSWORD)
            .withCopyFileToContainer(MountableFile.forHostPath(REALM), "/opt/keycloak/data/import/realm-furnistore.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/furnistore").forPort(8080).withStartupTimeout(Duration.ofMinutes(4)));

    static String base;
    static String adminToken;

    @BeforeAll
    static void createTestClient() throws Exception {
        assertThat(Files.exists(REALM)).as(REALM.toString()).isTrue();
        base = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
        adminToken = token(base + "/realms/master", Map.of("client_id", "admin-cli", "grant_type", "password",
                "username", "admin", "password", "admin")).path("access_token").asString();
        // A direct-grant client exists only in this test; the committed realm has none.
        HttpResponse<String> created = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/admin/realms/furnistore/clients"))
                .header("Authorization", "Bearer " + adminToken).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"clientId": "contract-test", "publicClient": true, "standardFlowEnabled": false,
                         "directAccessGrantsEnabled": true}""")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    }

    @Test
    void demoUserTokenShouldCarryTenantUserAndAuthenticationMethod() throws Exception {
        JsonNode response = token(base + "/realms/furnistore", Map.of("client_id", "contract-test",
                "grant_type", "password", "username", "demo.manager", "password", DEMO_PASSWORD,
                "scope", "openid organization"));
        assertThat(response.has("access_token")).as(response.toString()).isTrue();

        Jwt jwt = NimbusJwtDecoder.withJwkSetUri(base + "/realms/furnistore/protocol/openid-connect/certs").build()
                .decode(response.path("access_token").asString());
        IdentityClaims claims = IdentityClaims.from(jwt, "tenant_id");

        assertThat(claims.userId()).isEqualTo(DEMO_USER);
        assertThat(claims.username()).isEqualTo("demo.manager");
        assertThat(claims.organizations()).singleElement().satisfies(organization -> {
            assertThat(organization.alias()).isEqualTo("demo-furniture");
            assertThat(organization.id()).isNotBlank();
            assertThat(organization.tenantId()).isEqualTo(DEMO_TENANT);
        });
        assertThat(claims.authenticationMethods()).contains("pwd");
        assertThat(claims.usedAnyOf(List.of("otp", "hwk"))).as("password only is not MFA").isFalse();
    }

    @Test
    void platformAdminMustEnrolMfaBeforeGettingTokens() throws Exception {
        JsonNode response = token(base + "/realms/furnistore", Map.of("client_id", "contract-test",
                "grant_type", "password", "username", "platform.admin", "password", "Fs9-Platform-Contract-Test-1",
                "scope", "openid"));
        assertThat(response.path("error").asString()).isEqualTo("invalid_grant");
        assertThat(response.path("error_description").asString()).containsIgnoringCase("not fully set up");
    }

    @Test
    void browserLoginShouldTagPasswordAndSecondFactorsWithAmrValues() throws Exception {
        JsonNode realm = get("/admin/realms/furnistore");
        assertThat(realm.path("browserFlow").asString()).isEqualTo("furnistore browser");

        JsonNode executions = get("/admin/realms/furnistore/authentication/flows/furnistore%20browser/executions");
        Map<String, String> references = new java.util.HashMap<>();
        for (JsonNode execution : executions) {
            if (execution.hasNonNull("authenticationConfig")) {
                JsonNode config = get("/admin/realms/furnistore/authentication/config/" + execution.path("authenticationConfig").asString());
                references.put(execution.path("providerId").asString(), config.path("config").path("default.reference.value").asString());
            }
        }
        assertThat(references).containsEntry("auth-username-password-form", "pwd")
                .containsEntry("auth-otp-form", "otp")
                .containsEntry("webauthn-authenticator", "hwk");
    }

    /** Session policy (CLAUDE.md decisions 2026-12-04): 1 h maximum, 15 min idle, MFA proof for the session. */
    @Test
    void sessionAndTokenLifetimesShouldMatchPolicy() throws Exception {
        JsonNode realm = get("/admin/realms/furnistore");
        assertThat(realm.path("ssoSessionMaxLifespan").asInt()).isEqualTo(3600);
        assertThat(realm.path("ssoSessionIdleTimeout").asInt()).isEqualTo(900);
        assertThat(realm.path("accessTokenLifespan").asInt()).isEqualTo(300);
        assertThat(realm.path("revokeRefreshToken").asBoolean()).isTrue();
        assertThat(realm.path("refreshTokenMaxReuse").asInt()).isZero();
        assertThat(realm.path("bruteForceProtected").asBoolean()).isTrue();

        JsonNode executions = get("/admin/realms/furnistore/authentication/flows/furnistore%20browser/executions");
        int amrConfigs = 0;
        for (JsonNode execution : executions) {
            if (!execution.hasNonNull("authenticationConfig")) {
                continue;
            }
            JsonNode config = get("/admin/realms/furnistore/authentication/config/"
                    + execution.path("authenticationConfig").asString()).path("config");
            if (config.hasNonNull("default.reference.value")) { // skip Keycloak's own non-amr configs
                amrConfigs++;
                assertThat(config.path("default.reference.maxAge").asString())
                        .as("amr validity of " + execution.path("providerId").asString()).isEqualTo("3600");
            }
        }
        assertThat(amrConfigs).as("password, otp and webauthn are tagged").isEqualTo(3);
    }

    /**
     * tenant-service's service account (ADR-0002): exactly the four realm-management roles, and the
     * kc-admin-api audience Keycloak 26.8 requires on Admin API tokens (without it every call is 401).
     */
    @Test
    void tenantServiceAccountShouldReachTheAdminApiWithOnlyItsRoles() throws Exception {
        JsonNode response = token(base + "/realms/furnistore", Map.of("client_id", "tenant-service-admin",
                "client_secret", "contract-admin-secret", "grant_type", "client_credentials"));
        assertThat(response.has("access_token")).as(response.toString()).isTrue();
        Jwt jwt = NimbusJwtDecoder.withJwkSetUri(base + "/realms/furnistore/protocol/openid-connect/certs").build()
                .decode(response.path("access_token").asString());
        assertThat(jwt.getAudience()).contains(base + "/admin/realms/furnistore");
        @SuppressWarnings("unchecked")
        Map<String, Map<String, List<String>>> resourceAccess = (Map<String, Map<String, List<String>>>) (Map<?, ?>) jwt.getClaimAsMap("resource_access");
        assertThat(resourceAccess.get("realm-management").get("roles"))
                .as("query-groups comes with view-users (Keycloak composite, read-only)")
                .containsExactlyInAnyOrder("manage-realm", "manage-users", "view-users", "query-users", "query-groups");

        HttpResponse<String> organizations = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/admin/realms/furnistore/organizations?max=1"))
                .header("Authorization", "Bearer " + response.path("access_token").asString()).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(organizations.statusCode()).as(organizations.body()).isEqualTo(200);
    }

    /** Invitation e-mails go to the realm's SMTP server (Mailpit locally) and return to the gateway sign-in. */
    @Test
    void realmShouldSendMailAndAcceptTheSetUpRedirect() throws Exception {
        JsonNode realm = get("/admin/realms/furnistore");
        assertThat(realm.path("smtpServer").path("host").asString()).isEqualTo("mailpit");
        assertThat(realm.path("smtpServer").path("port").asString()).isEqualTo("1025");
        JsonNode bff = get("/admin/realms/furnistore/clients?clientId=furnistore-bff").get(0);
        assertThat(texts(bff.path("redirectUris"))).contains("http://localhost:8080/oauth2/authorization/keycloak");
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new java.util.ArrayList<>();
        array.forEach(value -> values.add(value.asString()));
        return values;
    }

    private static JsonNode get(String path) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + adminToken).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + " " + response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode token(String realmUrl, Map<String, String> form) throws Exception {
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(realmUrl + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        return JSON.readTree(response.body());
    }
}
