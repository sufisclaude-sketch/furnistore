package com.furnistore.tenant.dev;

import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.branch.domain.Address;
import com.furnistore.tenant.branch.domain.BranchType;
import com.furnistore.tenant.identity.application.IdentityProviderException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import com.furnistore.tenant.tenant.application.SettingsService;
import com.furnistore.tenant.tenant.application.TenantAdministration;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.domain.Country;
import com.furnistore.tenant.tenant.domain.TenantStatus;
import com.furnistore.tenant.user.application.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * LOCAL DEVELOPMENT ONLY ({@code local} profile): creates the demo tenant "demo-furniture" (Saudi
 * Arabia, GROWTH plan) through the same services onboarding uses, with a Riyadh showroom and a
 * warehouse, and makes the Keycloak dev user {@code demo.manager} a store manager for every branch.
 * Ids match infra/docker-compose/keycloak/realm-furnistore.json. Idempotent: runs at every start.
 */
@Component
@Profile("local")
class DemoTenantSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoTenantSeeder.class);
    private static final UUID SEED_ACTOR = new UUID(0L, 1L);
    private static final String ALIAS = "demo-furniture";

    private final TenantService tenants;
    private final TenantAdministration administration;
    private final SettingsService settings;
    private final BranchService branches;
    private final AccessService access;
    private final UserService users;
    private final IdentityProviderPort identity;
    private final UUID demoTenantId;
    private final UUID demoUserId;

    DemoTenantSeeder(TenantService tenants, TenantAdministration administration, SettingsService settings,
                     BranchService branches, AccessService access, UserService users, IdentityProviderPort identity,
                     @Value("${furnistore.dev.demo-tenant-id}") UUID demoTenantId,
                     @Value("${furnistore.dev.demo-user-id}") UUID demoUserId) {
        this.tenants = tenants;
        this.administration = administration;
        this.settings = settings;
        this.branches = branches;
        this.access = access;
        this.users = users;
        this.identity = identity;
        this.demoTenantId = demoTenantId;
        this.demoUserId = demoUserId;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext seed = new TenantContext(demoTenantId, SEED_ACTOR, "dev-seed", Set.of(), Set.of(), true, true, null);
        TenantContext.runAs(seed, this::seed);
        log.info("Local demo tenant {} ready: user demo.manager is STORE_MANAGER", demoTenantId);
    }

    private void seed() {
        Optional<TenantStatus> status = tenants.statusOf(demoTenantId);
        if (status.isEmpty()) {
            administration.provision(ALIAS, "Demo Furniture Trading Co.", Country.SA, "GROWTH");
        }
        linkOrganization();
        settings.initialize(Country.SA);
        branches.createFirstBranch(new BranchService.BranchCommand("RYD-01", "Riyadh Showroom", "معرض الرياض",
                BranchType.STORE, null, new Address("King Fahd Road, Al Olaya", null, "Riyadh", null, "12214"), null));
        if (branches.all().stream().noneMatch(branch -> branch.code().equals("RYD-WH"))) {
            branches.create(new BranchService.BranchCommand("RYD-WH", "Riyadh Warehouse", "مستودع الرياض",
                    BranchType.WAREHOUSE, null, new Address("2nd Industrial City", null, "Riyadh", null, null), null));
        }
        access.ensureBuiltInRoles();
        users.addMember(demoUserId, "Demo Manager", "STORE_MANAGER");
        if (tenants.statusOf(demoTenantId).filter(TenantStatus.PROVISIONING::equals).isPresent()) {
            administration.activate();
        }
    }

    /** The realm file already has the organization; linking it lets the demo tenant invite users. */
    private void linkOrganization() {
        if (tenants.get(demoTenantId).idpOrganizationId() != null) {
            return;
        }
        try {
            identity.findOrganization(demoTenantId).ifPresent(administration::linkOrganization);
        } catch (IdentityProviderException e) {
            log.warn("Demo tenant not linked to its Keycloak organization yet (is Keycloak up?): {}", e.getMessage());
        }
    }
}
