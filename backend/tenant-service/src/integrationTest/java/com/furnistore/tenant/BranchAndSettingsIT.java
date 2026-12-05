package com.furnistore.tenant;

import com.furnistore.tenant.support.AbstractTenantServiceIT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.furnistore.tenant.TenantAdministrationIT.branch;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Branches, locations and settings: business rules, branch scope, optimistic locking and two-tenant
 * isolation (tenant B never reads or changes tenant A's rows; it gets 404, not 403).
 */
class BranchAndSettingsIT extends AbstractTenantServiceIT {

    @Test
    void shouldCreateBranchWithDefaultLocationsAndRejectDuplicateCodes() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        JsonNode warehouse = json(send("POST", "/api/v1/branches", tenant.adminToken(), branch("WH-01", "WAREHOUSE")), 201);
        assertThat(warehouse.path("timezone").asString()).isEqualTo("Asia/Riyadh");

        JsonNode locations = json(send("GET", "/api/v1/branches/" + warehouse.path("id").asString() + "/locations",
                tenant.adminToken(), null), 200);
        assertThat(texts(locations, "type")).containsExactly("STOCKROOM");

        assertProblem(send("POST", "/api/v1/branches", tenant.adminToken(), branch("WH-01", "WAREHOUSE")), 409, "DUPLICATE_CODE");
    }

    @Test
    void shouldRejectAStaleBranchVersion() throws Exception {
        TestTenant tenant = onboard("STARTER");
        Map<String, Object> update = branch("MAIN-01", "STORE");
        update.put("name", "Riyadh Flagship");
        update.put("version", 0);
        JsonNode updated = json(send("PUT", "/api/v1/branches/" + tenant.branchId(), tenant.adminToken(), update), 200);
        assertThat(updated.path("name").asString()).isEqualTo("Riyadh Flagship");

        update.put("name", "Lost update");
        assertProblem(send("PUT", "/api/v1/branches/" + tenant.branchId(), tenant.adminToken(), update), 409,
                "CONCURRENT_MODIFICATION");
    }

    @Test
    void shouldNotDeactivateTheLastActiveBranch() throws Exception {
        TestTenant tenant = onboard("STARTER");
        assertProblem(send("POST", "/api/v1/branches/" + tenant.branchId() + "/deactivate", tenant.adminToken(), null),
                422, "BUSINESS_RULE_VIOLATION");
    }

    @Test
    void shouldLetOnlyOneOfConcurrentBranchCreationsTakeTheLastPlaceOfThePlan() throws Exception {
        TestTenant tenant = onboard("STARTER"); // 2 branches, the first one exists
        List<Integer> statuses = concurrently(5, i -> send("POST", "/api/v1/branches", tenant.adminToken(),
                branch("RACE-0" + i, "WAREHOUSE")).statusCode());
        assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409, 409);
        assertThat(json(send("GET", "/api/v1/branches", tenant.adminToken(), null), 200)).hasSize(2);
    }

    @Test
    void shouldDeactivateAndReactivateABranchWithoutChangingItsCode() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        String jeddah = json(send("POST", "/api/v1/branches", tenant.adminToken(), branch("JED-01", "STORE")), 201)
                .path("id").asString();
        assertThat(json(send("GET", "/api/v1/branches/" + jeddah, tenant.adminToken(), null), 200)
                .path("code").asString()).isEqualTo("JED-01");

        Map<String, Object> renamed = branch("JED-02", "STORE");
        assertProblem(send("PUT", "/api/v1/branches/" + jeddah, tenant.adminToken(), renamed), 400, "VALIDATION_FAILED");

        JsonNode inactive = json(send("POST", "/api/v1/branches/" + jeddah + "/deactivate", tenant.adminToken(), null), 200);
        assertThat(inactive.path("active").asBoolean()).isFalse();
        assertProblem(send("POST", "/api/v1/branches/" + jeddah + "/locations", tenant.adminToken(), location("BIN-A1")),
                422, "BUSINESS_RULE_VIOLATION");

        JsonNode active = json(send("POST", "/api/v1/branches/" + jeddah + "/reactivate", tenant.adminToken(), null), 200);
        assertThat(active.path("active").asBoolean()).isTrue();
        assertThat(json(send("POST", "/api/v1/branches/" + jeddah + "/reactivate", tenant.adminToken(), null), 200)
                .path("active").asBoolean()).isTrue();
    }

    @Test
    void shouldUpdateALocationWithVersionAndFixedCode() throws Exception {
        TestTenant tenant = onboard("STARTER");
        String base = "/api/v1/branches/" + tenant.branchId() + "/locations";
        JsonNode bin = json(send("POST", base, tenant.adminToken(), location("BIN-A1")), 201);
        assertProblem(send("POST", base, tenant.adminToken(), location("BIN-A1")), 409, "DUPLICATE_CODE");

        Map<String, Object> update = location("BIN-A1");
        update.put("name", "Aisle A, bin 1 (closed)");
        update.put("active", false);
        update.put("version", bin.path("version").asLong());
        JsonNode updated = json(send("PUT", base + "/" + bin.path("id").asString(), tenant.adminToken(), update), 200);
        assertThat(updated.path("name").asString()).isEqualTo("Aisle A, bin 1 (closed)");
        assertThat(updated.path("active").asBoolean()).isFalse();

        assertProblem(send("PUT", base + "/" + bin.path("id").asString(), tenant.adminToken(), update), 409,
                "CONCURRENT_MODIFICATION");
        Map<String, Object> recoded = location("BIN-B1");
        assertProblem(send("PUT", base + "/" + bin.path("id").asString(), tenant.adminToken(), recoded), 400,
                "VALIDATION_FAILED");
        assertProblem(send("PUT", base + "/" + UUID.randomUUID(), tenant.adminToken(), recoded), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void shouldLimitBranchManagersToTheirOwnBranches() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        UUID jeddah = UUID.fromString(json(send("POST", "/api/v1/branches", tenant.adminToken(),
                branch("JED-01", "STORE")), 201).path("id").asString());
        json(send("POST", "/api/v1/roles", tenant.adminToken(), Map.of("code", "BRANCH_ADMIN",
                "name", "Branch administrator", "permissions", java.util.List.of("branch:manage", "tenant:read"))), 201);
        UUID manager = member(tenant, "BRANCH_ADMIN", tenant.branchId());
        String managerToken = tenant.token(manager, true);

        json(send("POST", "/api/v1/branches/" + tenant.branchId() + "/locations", managerToken, location("BIN-A1")), 201);
        assertProblem(send("POST", "/api/v1/branches/" + jeddah + "/locations", managerToken, location("BIN-A1")),
                403, "ACCESS_DENIED");
        assertProblem(send("POST", "/api/v1/branches", managerToken, branch("DMM-01", "STORE")), 403, "ACCESS_DENIED");

        JsonNode visible = json(send("GET", "/api/v1/branches", managerToken, null), 200);
        assertThat(texts(visible, "code")).containsExactly("MAIN-01");
        assertProblem(send("GET", "/api/v1/branches/" + jeddah, managerToken, null), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void shouldIsolateBranchesAndLocationsBetweenTenants() throws Exception {
        TestTenant a = onboard("STARTER");
        TestTenant b = onboard("STARTER");
        UUID locationOfA = UUID.fromString(json(send("GET", "/api/v1/branches/" + a.branchId() + "/locations",
                a.adminToken(), null), 200).get(0).path("id").asString());

        assertThat(texts(json(send("GET", "/api/v1/branches", b.adminToken(), null), 200), "id"))
                .containsExactly(b.branchId().toString());
        assertProblem(send("GET", "/api/v1/branches/" + a.branchId(), b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        Map<String, Object> update = branch("MAIN-01", "STORE");
        update.put("version", 0);
        assertProblem(send("PUT", "/api/v1/branches/" + a.branchId(), b.adminToken(), update), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/branches/" + a.branchId() + "/deactivate", b.adminToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/branches/" + a.branchId() + "/locations", b.adminToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/branches/" + a.branchId() + "/locations", b.adminToken(), location("BIN-X")),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/branches/" + b.branchId() + "/locations/" + locationOfA, b.adminToken(),
                location("SHOWROOM")), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void shouldUpdateSettingsWithVersionAndCurrencyChecks() throws Exception {
        TestTenant tenant = onboard("STARTER");
        JsonNode current = json(send("GET", "/api/v1/settings", tenant.adminToken(), null), 200);

        Map<String, Object> update = settings(current.path("version").asLong(), "SAR");
        JsonNode updated = json(send("PUT", "/api/v1/settings", tenant.adminToken(), update), 200);
        assertThat(updated.path("invoicePrefix").asString()).isEqualTo("RYD");
        assertThat(updated.path("adjustmentApprovalThreshold").path("amount").asString()).isEqualTo("5000.0000");

        assertProblem(send("PUT", "/api/v1/settings", tenant.adminToken(), update), 409, "CONCURRENT_MODIFICATION");
        assertProblem(send("PUT", "/api/v1/settings", tenant.adminToken(),
                settings(updated.path("version").asLong(), "INR")), 422, "CURRENCY_MISMATCH");
    }

    @Test
    void shouldIsolateSettingsAndRequirePermissions() throws Exception {
        TestTenant a = onboard("STARTER");
        TestTenant b = onboard("STARTER");
        JsonNode ofA = json(send("GET", "/api/v1/settings", a.adminToken(), null), 200);
        json(send("PUT", "/api/v1/settings", a.adminToken(), settings(ofA.path("version").asLong(), "SAR")), 200);

        JsonNode ofB = json(send("GET", "/api/v1/settings", b.adminToken(), null), 200);
        assertThat(ofB.path("invoicePrefix").asString()).as("A's change is not visible to B").isEqualTo("INV");

        UUID viewer = member(a, "VIEWER", null);
        assertProblem(send("GET", "/api/v1/settings", a.token(viewer, true), null), 403, "ACCESS_DENIED");
        assertProblem(send("PUT", "/api/v1/settings", a.token(a.adminId(), false),
                settings(ofA.path("version").asLong() + 1, "SAR")), 403, "MFA_REQUIRED");
    }

    private static Map<String, Object> location(String code) {
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("code", code);
        location.put("name", "Location " + code);
        location.put("type", "BIN");
        return location;
    }

    private static Map<String, Object> settings(long version, String thresholdCurrency) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("timezone", "Asia/Riyadh");
        settings.put("defaultLocale", "ar");
        settings.put("taxRegistrationNumber", "310123456700003");
        settings.put("invoicePrefix", "RYD");
        settings.put("allowNegativeStock", false);
        settings.put("adjustmentApprovalThreshold", Map.of("amount", "5000", "currency", thresholdCurrency));
        settings.put("discountApprovalPercent", "10.00");
        settings.put("version", version);
        return settings;
    }

}
