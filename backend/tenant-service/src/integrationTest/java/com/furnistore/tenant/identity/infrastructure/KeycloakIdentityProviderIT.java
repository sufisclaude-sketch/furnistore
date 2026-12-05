package com.furnistore.tenant.identity.infrastructure;

import com.furnistore.commons.security.IdentityClaims;
import com.furnistore.commons.test.TestImages;
import com.furnistore.tenant.identity.application.IdentityProviderPort.IdentityUser;
import com.furnistore.tenant.identity.application.IdentityProviderPort.NewIdentityUser;
import com.furnistore.tenant.identity.application.IdentityProviderPort.RequiredAction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Keycloak adapter against Keycloak 26.8.2 with the committed realm file, using the
 * {@code tenant-service-admin} service account exactly as in production, and Mailpit catching the
 * set-up e-mail. Ends with a token for a newly onboarded user carrying the new tenant.
 */
class KeycloakIdentityProviderIT {

    static final Path REALM = Path.of(System.getProperty("user.dir"))
            .resolve("../../infra/docker-compose/keycloak/realm-furnistore.json").normalize();
    static final String ADMIN_CLIENT_SECRET = "it-tenant-admin-secret";
    static final UUID DEMO_TENANT = UUID.fromString("0193a0c0-0000-7000-8000-000000000001");
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    static final JsonMapper JSON = JsonMapper.builder().build();

    static final Network NETWORK = Network.newNetwork();
    static final GenericContainer<?> MAILPIT = new GenericContainer<>(TestImages.MAILPIT)
            .withNetwork(NETWORK).withNetworkAliases("mailpit").withExposedPorts(8025)
            .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));
    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>(TestImages.KEYCLOAK)
            .withNetwork(NETWORK)
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withEnv("KC_BFF_CLIENT_SECRET", "it-bff-secret")
            .withEnv("KC_TENANT_ADMIN_CLIENT_SECRET", ADMIN_CLIENT_SECRET)
            .withEnv("KC_DEV_PLATFORM_ADMIN_PASSWORD", "Fs9-Platform-It-Test-1")
            .withEnv("KC_DEV_DEMO_PASSWORD", "Fs9-Demo-It-Test-1")
            .withCopyFileToContainer(MountableFile.forHostPath(REALM), "/opt/keycloak/data/import/realm-furnistore.json")
            .withExposedPorts(8080)
            // 6 minutes: start-dev rebuilds on every start, slow when Docker shares 4 GB with other containers
            .waitingFor(Wait.forHttp("/realms/furnistore").forPort(8080).withStartupTimeout(Duration.ofMinutes(6)));

    static String base;
    static KeycloakIdentityProvider provider;

    @BeforeAll
    static void start() {
        MAILPIT.start();
        KEYCLOAK.start();
        base = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
        provider = new KeycloakIdentityProvider(new KeycloakAdminProperties(URI.create(base), "furnistore",
                "tenant-service-admin", ADMIN_CLIENT_SECRET, "furnistore-bff",
                URI.create("http://localhost:8080/oauth2/authorization/keycloak"), Duration.ofHours(72),
                Duration.ofSeconds(10)), RestClient.builder());
    }

    @Test
    void shouldFindTheDemoOrganizationOfTheRealmFile() {
        assertThat(provider.findOrganization(DEMO_TENANT)).isPresent();
        assertThat(provider.findOrganization(UUID.randomUUID())).isEmpty();
    }

    @Test
    void shouldCreateOrganizationAndUserIdempotently() {
        UUID tenant = UUID.randomUUID();
        String alias = "kc-" + tenant.toString().substring(0, 8);

        String organization = provider.ensureOrganization(tenant, alias, "Keycloak Test Furniture");
        assertThat(provider.ensureOrganization(tenant, alias, "Keycloak Test Furniture")).isEqualTo(organization);
        assertThat(provider.findOrganization(tenant)).hasValue(organization);

        String email = alias + "@example.com";
        IdentityUser created = provider.ensureUser(new NewIdentityUser(email, "Faisal", "Al-Qahtani",
                EnumSet.allOf(RequiredAction.class)));
        IdentityUser again = provider.ensureUser(new NewIdentityUser(email, "Faisal", "Al-Qahtani",
                EnumSet.allOf(RequiredAction.class)));
        assertThat(created.created()).isTrue();
        assertThat(again).isEqualTo(new IdentityUser(created.id(), false));
        assertThat(provider.findUser(created.id())).hasValueSatisfying(profile -> {
            assertThat(profile.email()).isEqualTo(email);
            assertThat(profile.emailVerified()).isFalse();
        });
        assertThat(provider.hasSecondFactor(created.id())).isFalse();

        provider.addMember(organization, created.id());
        provider.addMember(organization, created.id());
        provider.removeMember(organization, created.id());
        provider.removeMember(organization, created.id());
        provider.requireActions(created.id(), EnumSet.of(RequiredAction.CONFIGURE_TOTP));
    }

    @Test
    void shouldSendTheSetUpEmailThroughTheRealmMailServer() throws Exception {
        String email = "mail-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        IdentityUser user = provider.ensureUser(new NewIdentityUser(email, "Layla", "Al-Harbi",
                EnumSet.of(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL)));

        provider.sendSetupEmail(user.id(), EnumSet.of(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL));

        String mailpit = "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025);
        Instant deadline = Instant.now().plusSeconds(30);
        boolean received = false;
        while (!received && Instant.now().isBefore(deadline)) {
            JsonNode messages = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create(mailpit + "/api/v1/messages")).GET()
                    .build(), HttpResponse.BodyHandlers.ofString()).body());
            for (JsonNode message : messages.path("messages")) {
                for (JsonNode to : message.path("To")) {
                    received |= email.equalsIgnoreCase(to.path("Address").asString());
                }
            }
            if (!received) {
                Thread.sleep(500);
            }
        }
        assertThat(received).as("set-up e-mail delivered to Mailpit").isTrue();
    }

    /** End to end: an organization made by the adapter puts its tenant into the member's token. */
    @Test
    void shouldIssueTokensCarryingTheNewTenant() throws Exception {
        UUID tenant = UUID.randomUUID();
        String alias = "tok-" + tenant.toString().substring(0, 8);
        String organization = provider.ensureOrganization(tenant, alias, "Token Test Furniture");
        String email = alias + "@example.com";
        IdentityUser user = provider.ensureUser(new NewIdentityUser(email, "Omar", "Al-Shehri", EnumSet.noneOf(RequiredAction.class)));
        provider.addMember(organization, user.id());

        String adminToken = form(base + "/realms/master/protocol/openid-connect/token", Map.of("client_id", "admin-cli",
                "grant_type", "password", "username", "admin", "password", "admin")).path("access_token").asString();
        adminCall("POST", "/admin/realms/furnistore/clients", adminToken, """
                {"clientId": "it-direct-grant-%s", "publicClient": true, "standardFlowEnabled": false,
                 "directAccessGrantsEnabled": true}""".formatted(alias));
        String password = "Fs9-Token-Test-" + alias.substring(4).toUpperCase() + "x";
        adminCall("PUT", "/admin/realms/furnistore/users/" + user.id() + "/reset-password", adminToken,
                "{\"type\": \"password\", \"value\": \"" + password + "\", \"temporary\": false}");
        adminCall("PUT", "/admin/realms/furnistore/users/" + user.id(), adminToken,
                "{\"emailVerified\": true, \"requiredActions\": []}");

        JsonNode tokens = form(base + "/realms/furnistore/protocol/openid-connect/token", Map.of(
                "client_id", "it-direct-grant-" + alias, "grant_type", "password", "username", email,
                "password", password, "scope", "openid organization"));
        assertThat(tokens.has("access_token")).as(tokens.toString()).isTrue();
        IdentityClaims claims = IdentityClaims.from(NimbusJwtDecoder
                .withJwkSetUri(base + "/realms/furnistore/protocol/openid-connect/certs").build()
                .decode(tokens.path("access_token").asString()), "tenant_id");
        assertThat(claims.userId()).isEqualTo(user.id());
        assertThat(claims.organizations()).singleElement().satisfies(org -> {
            assertThat(org.alias()).isEqualTo(alias);
            assertThat(org.tenantId()).isEqualTo(tenant);
        });
    }

    /**
     * An existing account (e-mail verified, e.g. someone who works for another tenant) is invited; a
     * second invite resends it (Keycloak would answer 409 to a duplicate) and voids the first link;
     * following the latest link joins the organization and lands on the FurniStore sign-in.
     */
    @Test
    void shouldInviteAnExistingAccountWhichJoinsByFollowingTheLatestLink() throws Exception {
        UUID tenant = UUID.randomUUID();
        String alias = "inv-" + tenant.toString().substring(0, 8);
        String organization = provider.ensureOrganization(tenant, alias, "Invitation Test Furniture");
        String email = alias + "@example.com";
        UUID user = verifiedAccount(email);

        provider.inviteToOrganization(organization, user);
        provider.inviteToOrganization(organization, user);

        assertThat(provider.isMember(organization, user)).isFalse();
        JsonNode invitations = adminGet("/admin/realms/furnistore/organizations/" + organization + "/invitations");
        assertThat(invitations).singleElement().satisfies(invitation -> {
            assertThat(invitation.path("status").asString()).isEqualTo("PENDING");
            assertThat(invitation.path("expiresAt").asLong() - invitation.path("sentDate").asLong())
                    .as("72 hours, as the set-up e-mail").isEqualTo(72 * 3600);
        });
        List<String> links = invitationLinks(email, 2);
        assertThat(new Browser().get(links.getLast()).body()).contains("no longer valid"); // the first, oldest mail

        Browser browser = new Browser();
        String confirmation = browser.open(links.getFirst());
        assertThat(confirmation).contains("You are about to join");
        HttpResponse<String> joined = browser.get(joinLink(confirmation));
        assertThat(joined.statusCode()).as(joined.body()).isEqualTo(302);
        assertThat(joined.headers().firstValue("Location")).hasValue("http://localhost:8080/oauth2/authorization/keycloak");
        assertThat(provider.isMember(organization, user)).isTrue();
        assertThat(adminGet("/admin/realms/furnistore/organizations/" + organization + "/invitations")).isEmpty();
    }

    @Test
    void shouldWithdrawAnInvitationSoItsLinkStopsWorking() throws Exception {
        UUID tenant = UUID.randomUUID();
        String alias = "wd-" + tenant.toString().substring(0, 8);
        String organization = provider.ensureOrganization(tenant, alias, "Withdrawn Test Furniture");
        String email = alias + "@example.com";
        UUID user = verifiedAccount(email);
        provider.inviteToOrganization(organization, user);

        provider.cancelInvitation(organization, user);
        provider.cancelInvitation(organization, user);

        assertThat(new Browser().get(invitationLinks(email, 1).getFirst()).body()).contains("no longer valid");
        assertThat(provider.isMember(organization, user)).isFalse();
    }

    @Test
    void shouldPointOlderOrganizationsAtTheSignInSoAcceptedInvitationsLandThere() throws Exception {
        UUID tenant = UUID.randomUUID();
        String alias = "red-" + tenant.toString().substring(0, 8);
        String organization = provider.ensureOrganization(tenant, alias, "Redirect Test Furniture");
        String path = "/admin/realms/furnistore/organizations/" + organization;
        assertThat(adminGet(path).path("redirectUrl").asString()).isEqualTo("http://localhost:8080/oauth2/authorization/keycloak");

        JsonNode older = adminGet(path);
        ((ObjectNode) older).remove("redirectUrl");
        adminCall("PUT", path, adminToken(), JSON.writeValueAsString(older));
        assertThat(adminGet(path).path("redirectUrl").asString("")).isEmpty();

        assertThat(provider.ensureOrganization(tenant, alias, "Redirect Test Furniture")).isEqualTo(organization);
        assertThat(adminGet(path).path("redirectUrl").asString()).isEqualTo("http://localhost:8080/oauth2/authorization/keycloak");
    }

    /** An account that can already sign in (verified e-mail), as for someone working for another tenant. */
    private static UUID verifiedAccount(String email) throws Exception {
        UUID user = provider.ensureUser(new NewIdentityUser(email, "Reem", "Al-Otaibi",
                EnumSet.noneOf(RequiredAction.class))).id();
        adminCall("PUT", "/admin/realms/furnistore/users/" + user, adminToken(), "{\"emailVerified\": true}");
        return user;
    }

    /** Invitation links e-mailed to {@code email}, newest first, once {@code expected} have arrived. */
    private static List<String> invitationLinks(String email, int expected) throws Exception {
        String mailpit = "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025);
        Instant deadline = Instant.now().plusSeconds(30);
        while (true) {
            JsonNode found = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create(mailpit + "/api/v1/search?query="
                    + URLEncoder.encode("to:" + email, StandardCharsets.UTF_8))).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body());
            List<String> links = new ArrayList<>();
            for (JsonNode message : found.path("messages")) { // newest first
                assertThat(message.path("Subject").asString()).contains("Invitation to join");
                String text = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create(mailpit + "/api/v1/message/"
                        + message.path("ID").asString())).GET().build(), HttpResponse.BodyHandlers.ofString()).body())
                        .path("Text").asString();
                Matcher link = ACTION_LINK.matcher(text);
                assertThat(link.find()).as(text).isTrue();
                links.add(link.group());
            }
            if (links.size() >= expected || Instant.now().isAfter(deadline)) {
                assertThat(links).hasSize(expected);
                return links;
            }
            Thread.sleep(500);
        }
    }

    private static final Pattern ACTION_LINK =
            Pattern.compile("https?://\\S+/login-actions/action-token\\?key=[A-Za-z0-9._-]+");
    private static final Pattern JOIN_HREF =
            Pattern.compile("href=\"(https?://[^\"]+/login-actions/action-token\\?[^\"]+)\"");

    private static String joinLink(String confirmationPage) {
        Matcher href = JOIN_HREF.matcher(confirmationPage);
        assertThat(href.find()).as("join link on the confirmation page").isTrue();
        return href.group(1).replace("&amp;", "&");
    }

    /**
     * A browser that keeps Keycloak's session cookies and does not follow redirects. Cookies are kept
     * by name only: Java's {@code CookieManager} drops Keycloak's {@code Secure} cookies over plain
     * http to localhost, which a real browser accepts for localhost.
     */
    private static final class Browser {

        private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10)).build();
        private final Map<String, String> cookies = new LinkedHashMap<>();

        HttpResponse<String> get(String url) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).GET();
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                        .collect(Collectors.joining("; ")));
            }
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (String header : response.headers().allValues("Set-Cookie")) {
                String pair = header.split(";", 2)[0];
                int equals = pair.indexOf('=');
                if (equals > 0) {
                    cookies.put(pair.substring(0, equals).trim(), pair.substring(equals + 1).trim());
                }
            }
            return response;
        }

        String open(String url) throws Exception {
            HttpResponse<String> response = get(url);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            return response.body();
        }
    }

    private static String adminToken() throws Exception {
        return form(base + "/realms/master/protocol/openid-connect/token", Map.of("client_id", "admin-cli",
                "grant_type", "password", "username", "admin", "password", "admin")).path("access_token").asString();
    }

    private static JsonNode adminGet(String path) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + adminToken()).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("GET " + path + " " + response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static void adminCall(String method, String path, String token, String body) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(method + " " + path + " " + response.body()).isBetween(200, 299);
    }

    private static JsonNode form(String url, Map<String, String> form) throws Exception {
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString()).body());
    }
}
