package com.furnistore.tenant;

import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.tenant.access.api.event.AccessChanged;
import com.furnistore.tenant.identity.application.IdentityProviderPort.RequiredAction;
import com.furnistore.tenant.support.AbstractTenantServiceIT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Users and roles: invitations, first sign-in, deactivation, custom roles, the no-escalation and
 * last-administrator rules, plan user limits and two-tenant isolation.
 */
class UserAndRoleIT extends AbstractTenantServiceIT {

    @Test
    void shouldInviteAUserWhoBecomesActiveAtFirstSignIn() throws Exception {
        TestTenant tenant = onboard("STARTER");
        String email = "layla-" + UUID.randomUUID() + "@example.com";

        JsonNode invited = json(send("POST", "/api/v1/users", tenant.adminToken(), invite(email,
                assignment("SALES_ASSOCIATE_X", null))), 400);
        assertThat(invited.path("code").asString()).isEqualTo("VALIDATION_FAILED"); // unknown role

        JsonNode user = json(send("POST", "/api/v1/users", tenant.adminToken(), invite(email,
                assignment("CASHIER", tenant.branchId()))), 201);
        UUID userId = UUID.fromString(user.path("userId").asString());
        assertThat(user.path("status").asString()).isEqualTo("INVITED");
        assertThat(user.path("email").asString()).isEqualTo(email);
        assertThat(user.path("inviteSentAt").isNull()).isFalse();
        assertThat(identity.emailsTo(userId)).singleElement().satisfies(sent -> assertThat(sent.actions())
                .as("cashier permissions need no MFA").containsExactlyInAnyOrder(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL));
        assertThat(identity.isMember(identity.organizationOf(tenant.id()).orElseThrow(), userId)).isTrue();

        JsonNode me = json(send("GET", "/api/v1/me", tenant.token(userId, false), null), 200);
        assertThat(texts(me.path("branchIds"), null)).containsExactly(tenant.branchId().toString());
        JsonNode afterSignIn = json(send("GET", "/api/v1/users/" + userId, tenant.adminToken(), null), 200);
        assertThat(afterSignIn.path("status").asString()).isEqualTo("ACTIVE");

        assertProblem(send("POST", "/api/v1/users", tenant.adminToken(), invite(email, assignment("CASHIER", null))),
                409, "USER_ALREADY_MEMBER");
        JsonNode list = json(send("GET", "/api/v1/users?status=ACTIVE", tenant.adminToken(), null), 200);
        assertThat(texts(list.path("items"), "userId")).contains(userId.toString());
    }

    @Test
    void shouldAskAdministrativeRolesToEnrolASecondFactor() throws Exception {
        TestTenant tenant = onboard("STARTER");
        UUID admin = member(tenant, "TENANT_ADMIN", null);
        assertThat(identity.emailsTo(admin)).singleElement()
                .satisfies(sent -> assertThat(sent.actions()).contains(RequiredAction.CONFIGURE_TOTP));
    }

    @Test
    void shouldNeverLetCallersGrantMoreThanTheyHold() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        json(send("POST", "/api/v1/roles", tenant.adminToken(), role("USER_ADMIN", List.of("user:invite", "user:read",
                "role:manage"))), 201);
        UUID userAdmin = member(tenant, "USER_ADMIN", null);
        String token = tenant.token(userAdmin, true);

        assertProblem(send("POST", "/api/v1/users", token, invite("x-" + UUID.randomUUID() + "@example.com",
                assignment("TENANT_ADMIN", null))), 403, "ACCESS_DENIED");
        assertProblem(send("POST", "/api/v1/roles", token, role("SNEAKY", List.of("invoice:void"))), 403, "ACCESS_DENIED");
        assertProblem(send("PUT", "/api/v1/users/" + tenant.adminId() + "/roles", token,
                Map.of("roles", List.of())), 403, "ACCESS_DENIED");
        JsonNode ownRole = json(send("POST", "/api/v1/roles", token, role("READER", List.of("user:read"))), 201);
        assertThat(ownRole.path("builtIn").asBoolean()).isFalse();
    }

    @Test
    void shouldKeepAtLeastOneTenantAdministrator() throws Exception {
        TestTenant tenant = onboard("STARTER");
        assertProblem(send("PUT", "/api/v1/users/" + tenant.adminId() + "/roles", tenant.adminToken(),
                Map.of("roles", List.of(assignment("VIEWER", null)))), 409, "LAST_TENANT_ADMIN");
        assertProblem(send("POST", "/api/v1/users/" + tenant.adminId() + "/deactivate", tenant.adminToken(), null),
                409, "INVALID_USER_STATE");

        UUID second = member(tenant, "TENANT_ADMIN", null);
        assertProblem(send("PUT", "/api/v1/users/" + second + "/roles", tenant.adminToken(),
                Map.of("roles", List.of(assignment("TENANT_ADMIN", tenant.branchId())))), 400, "VALIDATION_FAILED");
        json(send("PUT", "/api/v1/users/" + tenant.adminId() + "/roles", tenant.token(second, true),
                Map.of("roles", List.of(assignment("VIEWER", null)))), 200);
    }

    @Test
    void shouldDeactivateAndReactivateUsers() throws Exception {
        TestTenant tenant = onboard("STARTER");
        UUID cashier = member(tenant, "CASHIER", null);
        String organization = identity.organizationOf(tenant.id()).orElseThrow();

        JsonNode deactivated = json(send("POST", "/api/v1/users/" + cashier + "/deactivate", tenant.adminToken(), null), 200);
        assertThat(deactivated.path("status").asString()).isEqualTo("DEACTIVATED");
        assertThat(deactivated.path("roles").isEmpty()).isTrue();
        assertThat(identity.isMember(organization, cashier)).isFalse();
        JsonNode me = json(send("GET", "/api/v1/me", tenant.token(cashier, false), null), 200);
        assertThat(me.path("permissions").isEmpty()).isTrue();

        assertProblem(send("PUT", "/api/v1/users/" + cashier + "/roles", tenant.adminToken(),
                Map.of("roles", List.of(assignment("CASHIER", null)))), 409, "INVALID_USER_STATE");
        JsonNode reactivated = json(send("POST", "/api/v1/users/" + cashier + "/reactivate", tenant.adminToken(), null), 200);
        assertThat(reactivated.path("status").asString()).isEqualTo("INVITED");
        assertThat(identity.isMember(organization, cashier)).isTrue();
    }

    @Test
    void shouldEnforceTheUserLimitOfThePlan() throws Exception {
        TestTenant tenant = onboard("STARTER"); // 10 users, the admin is one
        for (int i = 0; i < 9; i++) {
            member(tenant, "VIEWER", null);
        }
        assertProblem(send("POST", "/api/v1/users", tenant.adminToken(), invite("eleventh-" + UUID.randomUUID()
                + "@example.com", assignment("VIEWER", null))), 409, "PLAN_LIMIT_REACHED");
    }

    @Test
    void shouldManageCustomRolesButNotBuiltInOnes() throws Exception {
        TestTenant tenant = onboard("STARTER");
        JsonNode roles = json(send("GET", "/api/v1/roles", tenant.adminToken(), null), 200);
        String builtInId = roles.get(0).path("id").asString();
        assertThat(roles.get(0).path("builtIn").asBoolean()).isTrue();
        assertProblem(send("PUT", "/api/v1/roles/" + builtInId, tenant.adminToken(),
                Map.of("name", "Renamed", "permissions", List.of())), 409, "BUILT_IN_ROLE_READ_ONLY");
        assertProblem(send("POST", "/api/v1/roles", tenant.adminToken(),
                role("PLATFORM_LIKE", List.of("platform:tenant:manage"))), 400, "VALIDATION_FAILED");

        JsonNode custom = json(send("POST", "/api/v1/roles", tenant.adminToken(),
                role("SENIOR_SALES", List.of("invoice:create", "discount:approve"))), 201);
        String customId = custom.path("id").asString();
        UUID seller = member(tenant, "SENIOR_SALES", tenant.branchId());

        JsonNode updated = json(send("PUT", "/api/v1/roles/" + customId, tenant.adminToken(), Map.of("name",
                "Senior sales associate", "permissions", List.of("invoice:create"), "version", custom.path("version").asLong())), 200);
        assertThat(texts(updated.path("permissions"), null)).containsExactly("invoice:create");
        JsonNode me = json(send("GET", "/api/v1/me", tenant.token(seller, true), null), 200);
        assertThat(texts(me.path("permissions"), null)).containsExactly("invoice:create");

        var events = FurniStoreKafka.await(AccessChanged.TOPIC,
                record -> record.key().equals(tenant.id() + ":" + tenant.id()) && record.value().contains("ROLE_CHANGED"),
                Duration.ofSeconds(30));
        assertThat(events).as("tenant-wide eviction event").isNotEmpty();

        assertProblem(send("DELETE", "/api/v1/roles/" + customId, tenant.adminToken(), null), 409, "ROLE_IN_USE");
        json(send("PUT", "/api/v1/users/" + seller + "/roles", tenant.adminToken(),
                Map.of("roles", List.of(assignment("VIEWER", null)))), 200);
        assertThat(send("DELETE", "/api/v1/roles/" + customId, tenant.adminToken(), null).statusCode()).isEqualTo(204);

        var assigned = FurniStoreKafka.await(AccessChanged.TOPIC,
                record -> record.key().equals(tenant.id() + ":" + seller), Duration.ofSeconds(30));
        assertThat(assigned).as("per-user eviction event").isNotEmpty();
    }

    @Test
    void shouldIsolateUsersAndRolesBetweenTenants() throws Exception {
        TestTenant a = onboard("STARTER");
        TestTenant b = onboard("STARTER");
        UUID cashierOfA = member(a, "CASHIER", null);
        String roleOfA = json(send("POST", "/api/v1/roles", a.adminToken(), role("A_ONLY", List.of("invoice:read"))), 201)
                .path("id").asString();

        JsonNode usersOfB = json(send("GET", "/api/v1/users", b.adminToken(), null), 200);
        assertThat(texts(usersOfB.path("items"), "userId")).containsExactly(b.adminId().toString());
        assertProblem(send("GET", "/api/v1/users/" + cashierOfA, b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/users/" + cashierOfA + "/roles", b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/users/" + cashierOfA + "/roles", b.adminToken(),
                Map.of("roles", List.of())), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/users/" + cashierOfA + "/deactivate", b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/roles/" + roleOfA, b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("DELETE", "/api/v1/roles/" + roleOfA, b.adminToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertThat(texts(json(send("GET", "/api/v1/roles", b.adminToken(), null), 200), "code")).doesNotContain("A_ONLY");
        assertProblem(send("PUT", "/api/v1/users/" + b.adminId() + "/roles", b.adminToken(), Map.of("roles",
                List.of(assignment("TENANT_ADMIN", null), assignment("CASHIER", a.branchId())))), 422, "BUSINESS_RULE_VIOLATION");
        // same answer as for an id that exists nowhere: nothing reveals that the branch belongs to tenant A

        JsonNode tenantProfile = json(send("GET", "/api/v1/tenant", b.adminToken(), null), 200);
        assertThat(tenantProfile.path("id").asString()).isEqualTo(b.id().toString());
    }

    @Test
    void shouldRequireUserPermissions() throws Exception {
        TestTenant tenant = onboard("STARTER");
        UUID cashier = member(tenant, "CASHIER", null);
        String token = tenant.token(cashier, true);
        assertProblem(send("GET", "/api/v1/users", token, null), 403, "ACCESS_DENIED");
        assertProblem(send("GET", "/api/v1/roles", token, null), 403, "ACCESS_DENIED");
        assertProblem(send("GET", "/api/v1/permissions", token, null), 403, "ACCESS_DENIED");
        assertProblem(send("POST", "/api/v1/users", tenant.token(tenant.adminId(), false), invite("nomfa@example.com",
                assignment("VIEWER", null))), 403, "MFA_REQUIRED");
        JsonNode permissions = json(send("GET", "/api/v1/permissions", tenant.adminToken(), null), 200);
        assertThat(texts(permissions, "code")).contains("invoice:void").doesNotContain("platform:tenant:manage");
    }

    @Test
    void shouldInviteAnExistingAccountWhichJoinsOnlyByAccepting() throws Exception {
        TestTenant tenant = onboard("STARTER");
        String organization = identity.organizationOf(tenant.id()).orElseThrow();
        String email = "works-elsewhere-" + UUID.randomUUID() + "@example.com";
        UUID existing = identity.existingAccount(email, false);

        JsonNode user = json(send("POST", "/api/v1/users", tenant.adminToken(), invite(email,
                assignment("CASHIER", tenant.branchId()))), 201);
        assertThat(user.path("userId").asString()).isEqualTo(existing.toString());
        assertThat(user.path("status").asString()).isEqualTo("INVITED");
        assertThat(user.path("inviteSentAt").isNull()).isFalse();
        assertThat(identity.invitationsSentTo(existing)).isEqualTo(1);
        assertThat(identity.emailsTo(existing)).as("keeps its password: no set-up e-mail").isEmpty();
        assertThat(identity.isMember(organization, existing)).isFalse();

        json(send("POST", "/api/v1/users/" + existing + "/resend-invite", tenant.adminToken(), null), 200);
        assertThat(identity.invitationsSentTo(existing)).isEqualTo(2);

        identity.acceptInvitation(organization, existing);
        json(send("GET", "/api/v1/me", tenant.token(existing, false), null), 200);
        assertThat(json(send("GET", "/api/v1/users/" + existing, tenant.adminToken(), null), 200)
                .path("status").asString()).isEqualTo("ACTIVE");
        assertProblem(send("POST", "/api/v1/users/" + existing + "/resend-invite", tenant.adminToken(), null),
                409, "INVALID_USER_STATE");
    }

    @Test
    void shouldWithdrawAPendingInvitationOnDeactivationAndInviteAgainOnReactivation() throws Exception {
        TestTenant tenant = onboard("STARTER");
        String organization = identity.organizationOf(tenant.id()).orElseThrow();
        UUID existing = identity.existingAccount("pending-" + UUID.randomUUID() + "@example.com", true);
        String email = identity.findUser(existing).orElseThrow().email();
        json(send("POST", "/api/v1/users", tenant.adminToken(), invite(email, assignment("VIEWER", null))), 201);
        assertThat(identity.hasPendingInvitation(organization, existing)).isTrue();

        json(send("POST", "/api/v1/users/" + existing + "/deactivate", tenant.adminToken(), null), 200);
        assertThat(identity.hasPendingInvitation(organization, existing)).as("old link stops working").isFalse();

        JsonNode reactivated = json(send("POST", "/api/v1/users/" + existing + "/reactivate", tenant.adminToken(), null), 200);
        assertThat(reactivated.path("status").asString()).isEqualTo("INVITED");
        assertThat(identity.hasPendingInvitation(organization, existing)).as("never signed in: invited again").isTrue();
        assertThat(identity.isMember(organization, existing)).isFalse();
    }

    @Test
    void shouldSendTheSetUpEmailToAnAccountThatNeverFinishedSetUp() throws Exception {
        TestTenant first = onboard("STARTER");
        TestTenant second = onboard("STARTER");
        String email = "unfinished-" + UUID.randomUUID() + "@example.com";
        UUID userId = UUID.fromString(json(send("POST", "/api/v1/users", first.adminToken(),
                invite(email, assignment("VIEWER", null))), 201).path("userId").asString());

        json(send("POST", "/api/v1/users", second.adminToken(), invite(email, assignment("VIEWER", null))), 201);

        assertThat(identity.invitationsSentTo(userId)).as("cannot sign in yet: no invitation").isZero();
        assertThat(identity.emailsTo(userId)).hasSize(2);
        assertThat(identity.isMember(identity.organizationOf(second.id()).orElseThrow(), userId)).isTrue();
    }

    @Test
    void shouldShowBranchManagersOnlyTheMembersOfTheirBranches() throws Exception {
        TestTenant tenant = onboard("GROWTH");
        UUID jeddah = UUID.fromString(json(send("POST", "/api/v1/branches", tenant.adminToken(),
                TenantAdministrationIT.branch("JED-01", "STORE")), 201).path("id").asString());
        json(send("POST", "/api/v1/roles", tenant.adminToken(), role("BRANCH_PEOPLE",
                List.of("user:read", "user:manage", "role:manage"))), 201);
        UUID manager = member(tenant, "BRANCH_PEOPLE", tenant.branchId());
        UUID localCashier = member(tenant, "CASHIER", tenant.branchId());
        UUID jeddahCashier = member(tenant, "CASHIER", jeddah);
        UUID tenantWideViewer = member(tenant, "VIEWER", null);
        String managerToken = tenant.token(manager, true);

        JsonNode visible = json(send("GET", "/api/v1/users", managerToken, null), 200);
        assertThat(texts(visible.path("items"), "userId"))
                .containsExactlyInAnyOrder(manager.toString(), localCashier.toString());
        assertThat(texts(json(send("GET", "/api/v1/users?status=INVITED", managerToken, null), 200).path("items"), "userId"))
                .containsExactlyInAnyOrder(manager.toString(), localCashier.toString());
        json(send("GET", "/api/v1/users/" + localCashier, managerToken, null), 200);
        for (UUID hidden : List.of(jeddahCashier, tenantWideViewer, tenant.adminId())) {
            assertProblem(send("GET", "/api/v1/users/" + hidden, managerToken, null), 404, "RESOURCE_NOT_FOUND");
            assertProblem(send("GET", "/api/v1/users/" + hidden + "/roles", managerToken, null), 404, "RESOURCE_NOT_FOUND");
            assertProblem(send("POST", "/api/v1/users/" + hidden + "/deactivate", managerToken, null), 404, "RESOURCE_NOT_FOUND");
        }

        JsonNode all = json(send("GET", "/api/v1/users", tenant.adminToken(), null), 200);
        assertThat(texts(all.path("items"), "userId")).contains(jeddahCashier.toString(), tenantWideViewer.toString(),
                tenant.adminId().toString());
    }

    @Test
    void shouldLetOnlyOneOfConcurrentInvitationsTakeTheLastPlaceOfThePlan() throws Exception {
        TestTenant tenant = onboard("STARTER"); // 10 users, the admin is one
        for (int i = 0; i < 8; i++) {
            member(tenant, "VIEWER", null);
        }
        List<Integer> statuses = concurrently(4, i -> send("POST", "/api/v1/users", tenant.adminToken(),
                invite("race-" + i + "-" + UUID.randomUUID() + "@example.com", assignment("VIEWER", null))).statusCode());
        assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
        assertThat(json(send("GET", "/api/v1/tenant", tenant.adminToken(), null), 200)
                .path("usage").path("users").asLong()).isEqualTo(10);
    }

    private static Map<String, Object> invite(String email, Map<String, Object> role) {
        return Map.of("email", email, "firstName", "Layla", "lastName", "Al-Harbi", "roles", List.of(role));
    }

    private static Map<String, Object> assignment(String roleCode, UUID branchId) {
        Map<String, Object> assignment = new LinkedHashMap<>();
        assignment.put("roleCode", roleCode);
        assignment.put("branchId", branchId);
        return assignment;
    }

    private static Map<String, Object> role(String code, List<String> permissions) {
        return Map.of("code", code, "name", "Role " + code, "permissions", permissions);
    }
}
