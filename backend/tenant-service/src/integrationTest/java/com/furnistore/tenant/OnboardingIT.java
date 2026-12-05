package com.furnistore.tenant;

import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.tenant.identity.application.IdentityProviderPort.RequiredAction;
import com.furnistore.tenant.support.AbstractTenantServiceIT;
import com.furnistore.tenant.support.FakeIdentityProvider;
import com.furnistore.tenant.tenant.api.event.TenantChanged;
import com.furnistore.tenant.tenant.domain.Country;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Onboarding saga through the platform API, with the fake identity provider. */
class OnboardingIT extends AbstractTenantServiceIT {

    @Test
    void shouldOnboardTenantWithOrganizationSettingsBranchRolesAndAdmin() throws Exception {
        String alias = uniqueAlias();
        JsonNode result = json(send("POST", "/api/v1/platform/tenants", platformToken(),
                onboardingRequest(alias, Country.SA, "GROWTH", alias + "@example.com")), 201);

        UUID tenantId = UUID.fromString(result.path("tenant").path("id").asString());
        UUID adminId = UUID.fromString(result.path("adminUserId").asString());
        assertThat(result.path("tenant").path("status").asString()).isEqualTo("ACTIVE");
        assertThat(result.path("tenant").path("currency").asString()).isEqualTo("SAR");
        assertThat(result.path("tenant").path("identityLinked").asBoolean()).isTrue();
        assertThat(result.path("setupEmailSent").asBoolean()).isTrue();

        String organization = identity.organizationOf(tenantId).orElseThrow();
        assertThat(identity.isMember(organization, adminId)).isTrue();
        assertThat(identity.emailsTo(adminId)).singleElement().satisfies(email -> assertThat(email.actions())
                .containsExactlyInAnyOrder(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL, RequiredAction.CONFIGURE_TOTP));

        String adminToken = IDENTITY.token().subject(adminId).tenant(alias, tenantId).mfa().build();
        JsonNode me = json(send("GET", "/api/v1/me", adminToken, null), 200);
        assertThat(texts(me.path("roles"), "code")).containsExactly("TENANT_ADMIN");
        assertThat(me.path("allBranches").asBoolean()).isTrue();
        assertThat(texts(me.path("branches"), "code")).containsExactly("MAIN-01");

        JsonNode settings = json(send("GET", "/api/v1/settings", adminToken, null), 200);
        assertThat(settings.path("timezone").asString()).isEqualTo("Asia/Riyadh");

        JsonNode branches = json(send("GET", "/api/v1/branches", adminToken, null), 200);
        UUID branchId = UUID.fromString(branches.get(0).path("id").asString());
        JsonNode locations = json(send("GET", "/api/v1/branches/" + branchId + "/locations", adminToken, null), 200);
        assertThat(texts(locations, "type")).containsExactlyInAnyOrder("SHOWROOM", "STOCKROOM");

        JsonNode user = json(send("GET", "/api/v1/users/" + adminId, adminToken, null), 200);
        assertThat(user.path("status").asString()).isEqualTo("ACTIVE"); // /me above was the first sign-in
        assertThat(user.path("email").asString()).isEqualTo(alias + "@example.com");

        var records = FurniStoreKafka.await(TenantChanged.TOPIC,
                record -> record.key().startsWith(tenantId + ":") && record.value().contains("ONBOARDED"),
                Duration.ofSeconds(30));
        assertThat(records).isNotEmpty();
        assertThat(FurniStoreKafka.header(records.getFirst(), CloudEventHeaders.TENANT_ID)).isEqualTo(tenantId.toString());
        assertThat(FurniStoreKafka.header(records.getFirst(), CloudEventHeaders.SOURCE)).isEqualTo("/furnistore/tenant-service");
    }

    @Test
    void shouldResumeWhenTheSameRequestIsSentAgainAfterAFailedStep() throws Exception {
        String alias = uniqueAlias();
        Map<String, Object> request = onboardingRequest(alias, Country.SA, "STARTER", alias + "@example.com");
        identity.failNext("addMember", 1);

        assertProblem(send("POST", "/api/v1/platform/tenants", platformToken(), request), 502, "ONBOARDING_INCOMPLETE");
        JsonNode list = json(send("GET", "/api/v1/platform/tenants?status=FAILED&size=200", platformToken(), null), 200);
        JsonNode failed = null;
        for (JsonNode tenant : list.path("items")) {
            if (tenant.path("alias").asString().equals(alias)) {
                failed = tenant;
            }
        }
        assertThat(failed).isNotNull();
        assertThat(failed.path("failedStep").asString()).isEqualTo("ADMIN_ACCOUNT");

        JsonNode resumed = json(send("POST", "/api/v1/platform/tenants", platformToken(), request), 201);
        assertThat(resumed.path("tenant").path("id").asString()).isEqualTo(failed.path("id").asString());
        assertThat(resumed.path("tenant").path("status").asString()).isEqualTo("ACTIVE");
        assertThat(resumed.path("tenant").path("failedStep").isNull()).isTrue();
    }

    @Test
    void shouldRefuseAnAliasThatIsTaken() throws Exception {
        TestTenant existing = onboard("STARTER");
        assertProblem(send("POST", "/api/v1/platform/tenants", platformToken(),
                onboardingRequest(existing.alias(), Country.SA, "STARTER", "other@example.com")), 409, "TENANT_ALIAS_TAKEN");
    }

    @Test
    void shouldInviteAnExistingAccountInsteadOfAddingItWithoutConsent() throws Exception {
        String email = "owner-" + UUID.randomUUID() + "@example.com";
        UUID existing = identity.existingAccount(email, true);
        String alias = uniqueAlias();

        JsonNode result = json(send("POST", "/api/v1/platform/tenants", platformToken(),
                onboardingRequest(alias, Country.SA, "STARTER", email)), 201);

        UUID tenantId = UUID.fromString(result.path("tenant").path("id").asString());
        String organization = identity.organizationOf(tenantId).orElseThrow();
        assertThat(result.path("adminUserId").asString()).isEqualTo(existing.toString());
        assertThat(result.path("setupEmailSent").asBoolean()).as("invitation sent").isTrue();
        assertThat(identity.emailsTo(existing)).as("keeps its password: no set-up e-mail").isEmpty();
        assertThat(identity.invitationsSentTo(existing)).isEqualTo(1);
        assertThat(identity.isMember(organization, existing)).as("member only after accepting").isFalse();

        identity.acceptInvitation(organization, existing);
        assertThat(identity.isMember(organization, existing)).isTrue();
    }

    @Test
    void shouldAskAnExistingAdminWithoutSecondFactorToEnrolOneWhenAccepting() throws Exception {
        String email = "owner-" + UUID.randomUUID() + "@example.com";
        UUID existing = identity.existingAccount(email, false);

        json(send("POST", "/api/v1/platform/tenants", platformToken(),
                onboardingRequest(uniqueAlias(), Country.SA, "STARTER", email)), 201);

        assertThat(identity.invitationsSentTo(existing)).isEqualTo(1);
        assertThat(identity.emailsTo(existing)).isEmpty();
        assertThat(identity.account(email).map(FakeIdentityProvider.Account::requiredActions).orElseThrow())
                .as("asked at the sign-in that accepts the invitation")
                .contains(RequiredAction.CONFIGURE_TOTP);
    }

    @Test
    void shouldUseIndianCurrencyAndRequireTheGstStateCode() throws Exception {
        Map<String, Object> noState = onboardingRequest(uniqueAlias(), Country.IN, "STARTER", "in@example.com");
        @SuppressWarnings("unchecked")
        Map<String, Object> branch = (Map<String, Object>) noState.get("firstBranch");
        branch.put("stateCode", null);
        assertProblem(send("POST", "/api/v1/platform/tenants", platformToken(), noState), 400, "VALIDATION_FAILED");

        TestTenant india = onboard(Country.IN, "STARTER");
        JsonNode profile = json(send("GET", "/api/v1/tenant", india.adminToken(), null), 200);
        assertThat(profile.path("currency").asString()).isEqualTo("INR");
        JsonNode settings = json(send("GET", "/api/v1/settings", india.adminToken(), null), 200);
        assertThat(settings.path("timezone").asString()).isEqualTo("Asia/Kolkata");
    }

    @Test
    void shouldOnlyLetMfaVerifiedPlatformAdministratorsOnboard() throws Exception {
        TestTenant tenant = onboard("STARTER");
        Map<String, Object> request = onboardingRequest(uniqueAlias(), Country.SA, "STARTER", "x@example.com");

        assertProblem(send("POST", "/api/v1/platform/tenants", tenant.adminToken(), request), 403, "ACCESS_DENIED");
        String withoutMfa = IDENTITY.token().subject(PLATFORM_ADMIN).realmRole("PLATFORM_SUPER_ADMIN").build();
        assertProblem(send("POST", "/api/v1/platform/tenants", withoutMfa, request), 403, "MFA_REQUIRED");
    }

    @Test
    void shouldInviteAReplacementAdministrator() throws Exception {
        TestTenant tenant = onboard("STARTER");
        String email = "new-admin-" + UUID.randomUUID() + "@example.com";

        JsonNode result = json(send("POST", "/api/v1/platform/tenants/" + tenant.id() + "/admin-invite", platformToken(),
                Map.of("email", email, "firstName", "Noura", "lastName", "Al-Saud")), 200);

        UUID newAdmin = UUID.fromString(result.path("adminUserId").asString());
        JsonNode roles = json(send("GET", "/api/v1/users/" + newAdmin + "/roles", tenant.adminToken(), null), 200);
        assertThat(texts(roles, "roleCode")).containsExactly("TENANT_ADMIN");
        assertThat(identity.emailsTo(newAdmin)).hasSize(1);
    }
}
