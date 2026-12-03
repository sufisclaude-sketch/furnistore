package com.furnistore.commons.data.tenancy;

import com.furnistore.commons.security.TenantContext;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import java.util.UUID;

/**
 * Hibernate's tenant for each session = the {@link TenantContext} of the current request or task.
 * Without one, {@link #NO_TENANT}: queries return nothing and inserts fail. There is no root tenant.
 */
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {

    /** Stands for "no tenant"; never a real tenant id. */
    public static final UUID NO_TENANT = new UUID(0L, 0L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.currentTenantId().orElse(NO_TENANT);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return false;
    }
}
