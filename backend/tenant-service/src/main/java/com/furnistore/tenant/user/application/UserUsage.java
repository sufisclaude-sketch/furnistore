package com.furnistore.tenant.user.application;

import com.furnistore.tenant.tenant.application.UsageCounter;
import com.furnistore.tenant.user.domain.TenantUserRepository;
import com.furnistore.tenant.user.domain.TenantUserStatus;
import org.springframework.stereotype.Component;

/** Invited and active users count against the plan's user limit; deactivated ones do not. */
@Component
class UserUsage implements UsageCounter {

    private final TenantUserRepository users;

    UserUsage(TenantUserRepository users) {
        this.users = users;
    }

    @Override
    public Resource resource() {
        return Resource.USERS;
    }

    @Override
    public long count() {
        return users.countByStatusNot(TenantUserStatus.DEACTIVATED);
    }
}
