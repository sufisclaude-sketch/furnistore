package com.furnistore.commons.security;

import com.furnistore.commons.test.TestIdentityServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The full resource-server chain with real RS256 tokens from the in-process identity server:
 * authentication, tenant selection, permission and MFA checks, branch scope and fail-closed
 * permission lookups, all as RFC 9457 problems.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "furnistore.security.access-snapshot.cache-ttl=0s")
class ResourceServerSecurityTest {

    static final TestIdentityServer IDENTITY = TestIdentityServer.shared();
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final UUID TENANT = UUID.randomUUID();
    static final UUID RIYADH = UUID.randomUUID();
    static final UUID JEDDAH = UUID.randomUUID();

    @DynamicPropertySource
    static void identity(DynamicPropertyRegistry registry) {
        IDENTITY.register(registry);
    }

    @Value("${local.server.port}")
    int port;

    @AfterEach
    void restore() {
        IDENTITY.snapshotsAvailable(true);
    }

    @Test
    void shouldExposeTheBoundTenantContext() throws Exception {
        UUID user = UUID.randomUUID();
        IDENTITY.grant(TENANT, user, Set.of(Permissions.PRODUCT_READ), Set.of(RIYADH), false);
        String token = IDENTITY.token().subject(user).username("clerk").tenant("demo", TENANT).build();

        HttpResponse<String> response = call("/api/v1/test/context", token, null);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("tenantId").asString()).isEqualTo(TENANT.toString());
        assertThat(body.path("userId").asString()).isEqualTo(user.toString());
        assertThat(body.path("username").asString()).isEqualTo("clerk");
    }

    @Test
    void shouldAllowWithPermissionAndDenyWithout() throws Exception {
        UUID reader = UUID.randomUUID();
        IDENTITY.grant(TENANT, reader, Set.of(Permissions.PRODUCT_READ), Set.of(), true);
        String token = IDENTITY.token().subject(reader).tenant("demo", TENANT).build();

        assertThat(call("/api/v1/test/products", token, null).statusCode()).isEqualTo(200);
        assertProblem(call("/api/v1/test/invoices/void", token, null), 403, "ACCESS_DENIED");
    }

    @Test
    void shouldIgnorePlatformPermissionsFromTenantRoles() throws Exception {
        UUID user = UUID.randomUUID();
        IDENTITY.grant(TENANT, user, Set.of(Permissions.PLATFORM_TENANT_MANAGE), Set.of(), true);
        String token = IDENTITY.token().subject(user).tenant("demo", TENANT).mfa().build();

        assertProblem(call("/api/v1/test/platform", token, null), 403, "ACCESS_DENIED");
    }

    @Test
    void shouldGrantPlatformPermissionsToPlatformAdminsWithMfaOnly() throws Exception {
        String withMfa = IDENTITY.token().realmRole("PLATFORM_SUPER_ADMIN").mfa().build();
        String withoutMfa = IDENTITY.token().realmRole("PLATFORM_SUPER_ADMIN").build();

        assertThat(call("/api/v1/test/platform", withMfa, null).statusCode()).isEqualTo(200);
        assertProblem(call("/api/v1/test/platform", withoutMfa, null), 403, "MFA_REQUIRED");
    }

    @Test
    void shouldRequireMfaForAdministrativePermissions() throws Exception {
        UUID admin = UUID.randomUUID();
        IDENTITY.grant(TENANT, admin, BuiltInRole.TENANT_ADMIN.permissions(), Set.of(), true);

        assertProblem(call("/api/v1/test/users", IDENTITY.token().subject(admin).tenant("demo", TENANT).build(), null),
                403, "MFA_REQUIRED");
        assertThat(call("/api/v1/test/users", IDENTITY.token().subject(admin).tenant("demo", TENANT).mfa().build(), null)
                .statusCode()).isEqualTo(200);
    }

    @Test
    void shouldValidateBranchHeaderAgainstScope() throws Exception {
        UUID clerk = UUID.randomUUID();
        IDENTITY.grant(TENANT, clerk, Set.of(Permissions.STOCK_ADJUST), Set.of(RIYADH), false);
        String token = IDENTITY.token().subject(clerk).tenant("demo", TENANT).build();

        assertThat(call("/api/v1/test/branches/" + RIYADH + "/adjust", token, RIYADH.toString()).statusCode()).isEqualTo(200);
        assertProblem(call("/api/v1/test/branches/" + RIYADH + "/adjust", token, JEDDAH.toString()), 403, "BRANCH_NOT_ALLOWED");
        assertProblem(call("/api/v1/test/branches/" + RIYADH + "/adjust", token, "not-a-uuid"), 400, "MALFORMED_REQUEST");
        assertProblem(call("/api/v1/test/branches/" + JEDDAH + "/adjust", token, null), 403, "ACCESS_DENIED");
    }

    @Test
    void shouldFailClosedWhenPermissionsCannotBeLoaded() throws Exception {
        IDENTITY.snapshotsAvailable(false);
        String token = IDENTITY.token().tenant("demo", TENANT).build();

        assertProblem(call("/api/v1/test/products", token, null), 503, "SERVICE_UNAVAILABLE");
    }

    @Test
    void shouldRefuseEveryCallOfASuspendedTenant() throws Exception {
        UUID suspended = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        IDENTITY.grant(suspended, user, Set.of(Permissions.PRODUCT_READ), Set.of(), true);
        IDENTITY.tenantStatus(suspended, "SUSPENDED");
        String token = IDENTITY.token().subject(user).tenant("gone", suspended).build();

        assertProblem(call("/api/v1/test/products", token, null), 403, "TENANT_INACTIVE");

        IDENTITY.tenantStatus(suspended, "ACTIVE");
        assertThat(call("/api/v1/test/products", token, null).statusCode()).isEqualTo(200);
    }

    @Test
    void shouldDenyAnythingOutsideTheApi() throws Exception {
        String token = IDENTITY.token().tenant("demo", TENANT).build();
        assertProblem(call("/internal/anything", token, null), 403, "ACCESS_DENIED");
    }

    private HttpResponse<String> call(String path, String token, String branch) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token).GET();
        if (branch != null) {
            request.header("X-Branch-Id", branch);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }

    @SpringBootApplication
    static class TestApplication {

        @RestController
        @RequestMapping("/api/v1/test")
        static class TestController {

            @GetMapping("/context")
            Map<String, Object> context() {
                TenantContext context = TenantContext.require();
                return Map.of("tenantId", context.tenantId(), "userId", context.userId(), "username", context.username());
            }

            @GetMapping("/products")
            @PreAuthorize("@authz.can('product:read')")
            String products() {
                return "ok";
            }

            @GetMapping("/invoices/void")
            @PreAuthorize("@authz.can('invoice:void')")
            String voidInvoice() {
                return "ok";
            }

            @GetMapping("/users")
            @PreAuthorize("@authz.can('user:manage')")
            String users() {
                return "ok";
            }

            @GetMapping("/platform")
            @PreAuthorize("@authz.can('platform:tenant:manage')")
            String platform() {
                return "ok";
            }

            @GetMapping("/branches/{branchId}/adjust")
            @PreAuthorize("@authz.canInBranch('stock:adjust', #branchId)")
            String adjust(@PathVariable UUID branchId) {
                return "ok";
            }
        }
    }
}
