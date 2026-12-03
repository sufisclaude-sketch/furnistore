package com.furnistore.tenant.dev;

import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.application.AccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * LOCAL DEVELOPMENT ONLY ({@code local} profile): gives the demo tenant its built-in roles and makes
 * the Keycloak dev user {@code demo.manager} a store manager for every branch, so the login flow can
 * be tried before tenant onboarding exists (Step 3). Ids match infra/docker-compose/keycloak.
 */
@Component
@Profile("local")
class DemoTenantSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoTenantSeeder.class);
    private static final UUID SEED_ACTOR = new UUID(0L, 1L);

    private final AccessService accessService;
    private final UUID demoTenantId;
    private final UUID demoUserId;

    DemoTenantSeeder(AccessService accessService,
                     @Value("${furnistore.dev.demo-tenant-id}") UUID demoTenantId,
                     @Value("${furnistore.dev.demo-user-id}") UUID demoUserId) {
        this.accessService = accessService;
        this.demoTenantId = demoTenantId;
        this.demoUserId = demoUserId;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext seed = new TenantContext(demoTenantId, SEED_ACTOR, "dev-seed", Set.of(), Set.of(), true, false, null);
        TenantContext.runAs(seed, () -> {
            accessService.ensureBuiltInRoles();
            accessService.assign(demoUserId, "STORE_MANAGER", null);
        });
        log.info("Local demo tenant {} ready: user demo.manager is STORE_MANAGER", demoTenantId);
    }
}
