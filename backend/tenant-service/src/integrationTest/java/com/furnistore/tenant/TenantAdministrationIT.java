package com.furnistore.tenant;

import com.furnistore.tenant.support.AbstractTenantServiceIT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Platform administration of tenants and plans, the tenant status gate and plan limits. */
class TenantAdministrationIT extends AbstractTenantServiceIT {

    @Test
    void shouldRefuseEveryCallOfASuspendedTenantUntilReactivated() throws Exception {
        TestTenant tenant = onboard("STARTER");
        json(send("GET", "/api/v1/branches", tenant.adminToken(), null), 200);

        JsonNode suspended = json(send("POST", "/api/v1/platform/tenants/" + tenant.id() + "/suspend", platformToken(),
                Map.of("reason", "Subscription unpaid")), 200);
        assertThat(suspended.path("status").asString()).isEqualTo("SUSPENDED");
        assertProblem(send("GET", "/api/v1/branches", tenant.adminToken(), null), 403, "TENANT_INACTIVE");
        assertProblem(send("GET", "/api/v1/me", tenant.adminToken(), null), 403, "TENANT_INACTIVE");

        json(send("POST", "/api/v1/platform/tenants/" + tenant.id() + "/reactivate", platformToken(), null), 200);
        json(send("GET", "/api/v1/branches", tenant.adminToken(), null), 200);
    }

    @Test
    void shouldEnforceTheBranchLimitOfThePlan() throws Exception {
        TestTenant tenant = onboard("STARTER"); // 2 branches
        json(send("POST", "/api/v1/branches", tenant.adminToken(), branch("JED-01", "STORE")), 201);

        assertProblem(send("POST", "/api/v1/branches", tenant.adminToken(), branch("DMM-01", "STORE")), 409, "PLAN_LIMIT_REACHED");

        JsonNode profile = json(send("GET", "/api/v1/tenant", tenant.adminToken(), null), 200);
        assertThat(profile.path("usage").path("branches").asLong()).isEqualTo(2);
        assertThat(profile.path("plan").path("maxBranches").asInt()).isEqualTo(2);
    }

    @Test
    void shouldRefuseADowngradeBelowCurrentUsage() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        json(send("POST", "/api/v1/branches", tenant.adminToken(), branch("JED-01", "STORE")), 201);
        json(send("POST", "/api/v1/branches", tenant.adminToken(), branch("WH-01", "WAREHOUSE")), 201);

        assertProblem(send("PUT", "/api/v1/platform/tenants/" + tenant.id() + "/plan", platformToken(),
                Map.of("planCode", "STARTER")), 409, "PLAN_LIMIT_REACHED");
        JsonNode upgraded = json(send("PUT", "/api/v1/platform/tenants/" + tenant.id() + "/plan", platformToken(),
                Map.of("planCode", "ENTERPRISE")), 200);
        assertThat(upgraded.path("plan").path("code").asString()).isEqualTo("ENTERPRISE");
    }

    @Test
    void shouldShowFeatureFlagsInTheAccessSnapshot() throws Exception {
        TestTenant tenant = onboard("STARTER");
        json(send("PUT", "/api/v1/platform/tenants/" + tenant.id() + "/features/mobile-pos", platformToken(),
                Map.of("enabled", true)), 200);

        JsonNode me = json(send("GET", "/api/v1/me", tenant.adminToken(), null), 200);
        assertThat(texts(me.path("features"), null)).containsExactly("mobile-pos");
        JsonNode details = json(send("GET", "/api/v1/platform/tenants/" + tenant.id(), platformToken(), null), 200);
        assertThat(texts(details.path("features"), null)).containsExactly("mobile-pos");
        assertThat(details.path("usage").path("users").asLong()).isEqualTo(1);
    }

    @Test
    void shouldKeepPlatformEndpointsAwayFromTenantUsers() throws Exception {
        TestTenant tenant = onboard("STARTER");
        assertProblem(send("GET", "/api/v1/platform/tenants", tenant.adminToken(), null), 403, "ACCESS_DENIED");
        assertProblem(send("GET", "/api/v1/platform/plans", tenant.adminToken(), null), 403, "ACCESS_DENIED");
        assertProblem(send("POST", "/api/v1/platform/tenants/" + tenant.id() + "/suspend", tenant.adminToken(),
                Map.of("reason", "x")), 403, "ACCESS_DENIED");
    }

    @Test
    void shouldListTheSeededPlans() throws Exception {
        JsonNode plans = json(send("GET", "/api/v1/platform/plans", platformToken(), null), 200);
        assertThat(texts(plans, "code")).contains("STARTER", "GROWTH", "ENTERPRISE");
    }

    @Test
    void shouldCreateAndUpdatePlansWithFixedCodes() throws Exception {
        String code = "SHOWROOM_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("code", code);
        plan.put("name", "Showroom");
        plan.put("maxBranches", 3);
        plan.put("maxUsers", 15);
        JsonNode created = json(send("POST", "/api/v1/platform/plans", platformToken(), plan), 201);
        assertThat(created.path("maxBranches").asInt()).isEqualTo(3);
        assertThat(created.path("maxSkus").isNull()).isTrue();
        assertThat(created.path("active").asBoolean()).isTrue();
        assertProblem(send("POST", "/api/v1/platform/plans", platformToken(), plan), 409, "DUPLICATE_CODE");

        plan.put("name", "Showroom Plus");
        plan.put("maxSkus", 5000);
        plan.put("active", false);
        JsonNode updated = json(send("PUT", "/api/v1/platform/plans/" + code, platformToken(), plan), 200);
        assertThat(updated.path("name").asString()).isEqualTo("Showroom Plus");
        assertThat(updated.path("maxSkus").asInt()).isEqualTo(5000);
        assertThat(updated.path("active").asBoolean()).isFalse();

        assertProblem(send("PUT", "/api/v1/platform/plans/GROWTH", platformToken(), plan), 400, "VALIDATION_FAILED");
        plan.put("code", "NO_SUCH_PLAN");
        assertProblem(send("PUT", "/api/v1/platform/plans/NO_SUCH_PLAN", platformToken(), plan), 404, "RESOURCE_NOT_FOUND");
    }

    static Map<String, Object> branch(String code, String type) {
        Map<String, Object> branch = new LinkedHashMap<>();
        branch.put("code", code);
        branch.put("name", "Branch " + code);
        branch.put("type", type);
        return branch;
    }
}
