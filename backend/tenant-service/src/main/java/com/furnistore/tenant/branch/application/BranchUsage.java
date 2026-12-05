package com.furnistore.tenant.branch.application;

import com.furnistore.tenant.branch.domain.BranchRepository;
import com.furnistore.tenant.tenant.application.UsageCounter;
import org.springframework.stereotype.Component;

/** Active branches count against the plan's branch limit. */
@Component
class BranchUsage implements UsageCounter {

    private final BranchRepository branches;

    BranchUsage(BranchRepository branches) {
        this.branches = branches;
    }

    @Override
    public Resource resource() {
        return Resource.BRANCHES;
    }

    @Override
    public long count() {
        return branches.countByActiveTrue();
    }
}
