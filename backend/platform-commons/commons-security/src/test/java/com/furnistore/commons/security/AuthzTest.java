package com.furnistore.commons.security;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthzTest {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID BRANCH_RIYADH = UUID.randomUUID();
    private static final UUID BRANCH_JEDDAH = UUID.randomUUID();
    private final Authz authz = new Authz();

    @Test
    void shouldDenyEverythingWithoutContext() {
        assertThat(authz.can(Permissions.PRODUCT_READ)).isFalse();
        assertThat(authz.canInBranch(Permissions.STOCK_ADJUST, BRANCH_RIYADH)).isFalse();
        assertThat(authz.canInSelectedBranch(Permissions.STOCK_ADJUST)).isFalse();
    }

    @Test
    void shouldCheckPermissionsNotRoles() {
        TenantContext clerk = context(Set.of(Permissions.STOCK_ADJUST, Permissions.PRODUCT_READ), Set.of(BRANCH_RIYADH), false, false);
        TenantContext.runAs(clerk, () -> {
            assertThat(authz.can(Permissions.STOCK_ADJUST)).isTrue();
            assertThat(authz.can(Permissions.INVOICE_VOID)).isFalse();
        });
    }

    @Test
    void shouldLimitBranchScopedChecksToAssignedBranches() {
        TenantContext clerk = context(Set.of(Permissions.STOCK_ADJUST), Set.of(BRANCH_RIYADH), false, false);
        TenantContext.runAs(clerk, () -> {
            assertThat(authz.canInBranch(Permissions.STOCK_ADJUST, BRANCH_RIYADH)).isTrue();
            assertThat(authz.canInBranch(Permissions.STOCK_ADJUST, BRANCH_JEDDAH)).isFalse();
            assertThat(authz.canInBranch(Permissions.STOCK_ADJUST, null)).isFalse();
            assertThat(authz.canInSelectedBranch(Permissions.STOCK_ADJUST)).as("no branch selected").isFalse();
        });
        TenantContext.runAs(clerk.withBranch(BRANCH_RIYADH),
                () -> assertThat(authz.canInSelectedBranch(Permissions.STOCK_ADJUST)).isTrue());
        TenantContext admin = context(Set.of(Permissions.STOCK_ADJUST), Set.of(), true, false);
        TenantContext.runAs(admin, () -> assertThat(authz.canInBranch(Permissions.STOCK_ADJUST, BRANCH_JEDDAH)).isTrue());
    }

    @Test
    void shouldRequireMfaForAdministrativePermissions() {
        TenantContext withoutMfa = context(Set.of(Permissions.USER_MANAGE, Permissions.PRODUCT_READ), Set.of(), true, false);
        TenantContext.runAs(withoutMfa, () -> {
            assertThat(authz.can(Permissions.PRODUCT_READ)).isTrue();
            assertThatThrownBy(() -> authz.can(Permissions.USER_MANAGE))
                    .isInstanceOf(MfaRequiredException.class)
                    .hasMessageContaining("user:manage");
        });
        TenantContext withMfa = context(Set.of(Permissions.USER_MANAGE), Set.of(), true, true);
        TenantContext.runAs(withMfa, () -> assertThat(authz.can(Permissions.USER_MANAGE)).isTrue());
    }

    @Test
    void shouldNotAskForMfaWhenPermissionIsMissingAnyway() {
        TenantContext viewer = context(Set.of(Permissions.PRODUCT_READ), Set.of(), true, false);
        TenantContext.runAs(viewer, () -> assertThat(authz.can(Permissions.ROLE_MANAGE)).isFalse());
    }

    @Test
    void tenantContextShouldRequireATenant() {
        assertThatThrownBy(TenantContext::require).isInstanceOf(TenantNotSelectedException.class);
        TenantContext platform = new TenantContext(null, UUID.randomUUID(), "owner", Permissions.PLATFORM, Set.of(), false, true, null);
        TenantContext.runAs(platform, () -> {
            assertThat(TenantContext.currentTenantId()).isEmpty();
            assertThatThrownBy(TenantContext::require).isInstanceOf(TenantNotSelectedException.class);
        });
        assertThat(TenantContext.current()).as("unbound after the scope").isEmpty();
    }

    @Test
    void builtInRolesShouldOnlyUseKnownTenantPermissions() {
        for (BuiltInRole role : EnumSet.allOf(BuiltInRole.class)) {
            assertThat(role.permissions()).as(role.name()).isNotEmpty().allMatch(Permissions.TENANT::contains);
        }
        assertThat(BuiltInRole.TENANT_ADMIN.permissions()).containsExactlyInAnyOrderElementsOf(Permissions.TENANT);
        assertThat(BuiltInRole.TENANT_ADMIN.branchScoped()).isFalse();
        assertThat(BuiltInRole.CASHIER.branchScoped()).isTrue();
        assertThat(BuiltInRole.VIEWER.permissions()).noneMatch(p -> p.endsWith(":write") || p.endsWith(":manage"));
        assertThat(Permissions.REQUIRES_MFA).allMatch(Permissions::isKnown);
        assertThat(Permissions.TENANT).doesNotContainAnyElementsOf(Permissions.PLATFORM);
        assertThat(BuiltInRole.STORE_MANAGER.displayName()).isEqualTo("Store manager");
    }

    private static TenantContext context(Set<String> permissions, Set<UUID> branches, boolean allBranches, boolean mfa) {
        return new TenantContext(TENANT, UUID.randomUUID(), "tester", permissions, branches, allBranches, mfa, null);
    }
}
