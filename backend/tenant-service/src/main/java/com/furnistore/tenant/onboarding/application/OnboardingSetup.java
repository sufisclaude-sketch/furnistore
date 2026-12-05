package com.furnistore.tenant.onboarding.application;

import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.tenant.application.SettingsService;
import com.furnistore.tenant.tenant.domain.Country;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The tenant's own data created at onboarding, in one transaction; every part is skipped if it exists. */
@Component
class OnboardingSetup {

    private final SettingsService settings;
    private final BranchService branches;
    private final AccessService access;

    OnboardingSetup(SettingsService settings, BranchService branches, AccessService access) {
        this.settings = settings;
        this.branches = branches;
        this.access = access;
    }

    /** Call inside the new tenant's context. */
    @Transactional
    public void prepare(Country country, BranchService.BranchCommand firstBranch) {
        settings.initialize(country);
        branches.createFirstBranch(firstBranch);
        access.ensureBuiltInRoles();
    }
}
