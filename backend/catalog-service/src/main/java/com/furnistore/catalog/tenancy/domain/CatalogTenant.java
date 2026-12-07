package com.furnistore.catalog.tenancy.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Currency;

/**
 * catalog-service's copy of the tenant (latest {@code TenantChanged}): what the catalog needs to know
 * about it. One row per tenant; its row lock serialises the SKU-limit check.
 */
@Entity
@Table(name = "catalog_tenant")
public class CatalogTenant extends TenantScopedEntity {

    @Column(nullable = false, length = 2)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String country;

    @Column(nullable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "plan_code", nullable = false)
    private String planCode;

    @Column(name = "max_skus")
    private @Nullable Integer maxSkus;

    @Column(name = "source_occurred_at", nullable = false)
    private Instant sourceOccurredAt;

    protected CatalogTenant() {
    }

    public CatalogTenant(TenantState state) {
        apply(state);
    }

    /**
     * Takes the newer state; an event older than the one already applied (redelivered out of order)
     * changes nothing. Returns whether anything was applied.
     */
    public boolean update(TenantState state) {
        if (state.occurredAt().isBefore(sourceOccurredAt)) {
            return false;
        }
        apply(state);
        return true;
    }

    private void apply(TenantState state) {
        this.country = state.country();
        this.currency = state.currency();
        this.status = state.status();
        this.planCode = state.planCode();
        this.maxSkus = state.maxSkus();
        this.sourceOccurredAt = state.occurredAt();
    }

    public String getCountry() {
        return country;
    }

    public Currency getCurrency() {
        return Currency.getInstance(currency);
    }

    public String getStatus() {
        return status;
    }

    public String getPlanCode() {
        return planCode;
    }

    public @Nullable Integer getMaxSkus() {
        return maxSkus;
    }
}
