package com.furnistore.tenant;

import com.furnistore.commons.security.BuiltInRole;
import com.furnistore.commons.security.Permissions;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.support.AbstractTenantServiceIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code GET /api/v1/me}: access is computed per tenant from role assignments, and one tenant's
 * assignments never show up for another tenant, even for the same user id.
 */
class MeEndpointIT extends AbstractTenantServiceIT {

    @Autowired
    AccessService accessService;

    @Test
    void shouldReturnRolesPermissionsAndBranchScopeOfTheSelectedTenant() throws Exception {
        UUID tenant = activeTenant();
        UUID user = UUID.randomUUID();
        UUID riyadh = UUID.randomUUID();
        seed(tenant, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(user, "STORE_MANAGER", riyadh);
            accessService.assign(user, "VIEWER", null);
        });

        JsonNode me = me(IDENTITY.token().subject(user).username("riyadh.manager").tenant("acme", tenant).mfa().build());

        assertThat(me.path("tenantId").asString()).isEqualTo(tenant.toString());
        assertThat(me.path("userId").asString()).isEqualTo(user.toString());
        assertThat(me.path("username").asString()).isEqualTo("riyadh.manager");
        assertThat(codes(me.path("roles"))).containsExactly("STORE_MANAGER", "VIEWER");
        assertThat(strings(me.path("permissions"))).containsExactlyInAnyOrderElementsOf(
                union(BuiltInRole.STORE_MANAGER.permissions(), BuiltInRole.VIEWER.permissions()));
        assertThat(strings(me.path("branchIds"))).containsExactly(riyadh.toString());
        assertThat(me.path("allBranches").asBoolean()).isTrue();
        assertThat(me.path("mfa").asBoolean()).isTrue();
        assertThat(me.path("tenantStatus").asString()).isEqualTo("ACTIVE");
        assertThat(me.path("features").isArray()).isTrue();
    }

    @Test
    void shouldRefuseTenantsTheRegisterDoesNotKnowOrHasSuspended() throws Exception {
        assertProblem(get(port, "/api/v1/me", IDENTITY.token().tenant("ghost", UUID.randomUUID()).build()),
                403, "TENANT_INACTIVE");

        UUID tenant = activeTenant();
        UUID user = UUID.randomUUID();
        seed(tenant, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(user, "TENANT_ADMIN", null);
            administration.suspend("Unpaid invoices");
        });
        assertProblem(get(port, "/api/v1/me", IDENTITY.token().subject(user).tenant("acme", tenant).mfa().build()),
                403, "TENANT_INACTIVE");
    }

    @Test
    void shouldNeverMixAssignmentsOfDifferentTenants() throws Exception {
        UUID tenantA = activeTenant();
        UUID tenantB = activeTenant();
        UUID user = UUID.randomUUID();
        seed(tenantA, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(user, "TENANT_ADMIN", null);
        });
        seed(tenantB, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(user, "CASHIER", null);
        });

        JsonNode inA = me(IDENTITY.token().subject(user).tenant("a", tenantA).build());
        JsonNode inB = me(IDENTITY.token().subject(user).tenant("b", tenantB).build());

        assertThat(codes(inA.path("roles"))).containsExactly("TENANT_ADMIN");
        assertThat(codes(inB.path("roles"))).containsExactly("CASHIER");
        assertThat(strings(inB.path("permissions")))
                .containsExactlyInAnyOrderElementsOf(BuiltInRole.CASHIER.permissions())
                .doesNotContain(Permissions.USER_MANAGE, Permissions.ROLE_MANAGE);
    }

    @Test
    void shouldGiveNothingToAUserWithoutAssignmentsInTheTenant() throws Exception {
        UUID tenant = activeTenant();
        UUID member = UUID.randomUUID();
        seed(tenant, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(member, "TENANT_ADMIN", null);
        });

        JsonNode stranger = me(IDENTITY.token().tenant("acme", tenant).build());

        assertThat(stranger.path("roles").isEmpty()).isTrue();
        assertThat(stranger.path("permissions").isEmpty()).isTrue();
        assertThat(stranger.path("allBranches").asBoolean()).isFalse();
    }

    @Test
    void shouldDocumentTheEndpointWithProblemResponses() throws Exception {
        JsonNode spec = JSON.readTree(get(port, "/v3/api-docs/all", null).body());
        JsonNode operation = spec.path("paths").path("/api/v1/me").path("get");
        assertThat(operation.path("summary").asString()).isEqualTo("Who am I");
        assertThat(operation.path("responses").path("401").path("content").has("application/problem+json")).isTrue();
        assertThat(spec.path("components").path("schemas").has("Me")).isTrue();
    }

    private JsonNode me(String token) throws Exception {
        HttpResponse<String> response = get(port, "/api/v1/me", token);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private void seed(UUID tenant, Runnable work) {
        TenantContext.runAs(new TenantContext(tenant, UUID.randomUUID(), "seed", Set.of(), Set.of(), true, false, null), work);
    }

    private static List<String> codes(JsonNode roles) {
        List<String> codes = new ArrayList<>();
        roles.forEach(role -> codes.add(role.path("code").asString()));
        return codes;
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asString()));
        return values;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> result = new java.util.HashSet<>(a);
        result.addAll(b);
        return result;
    }
}
