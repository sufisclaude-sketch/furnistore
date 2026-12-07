package com.furnistore.catalog.pricing.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.util.Currency;

/**
 * A set of prices, tenant-wide, in the tenant's currency, e.g. {@code RETAIL} (the default, used by
 * tills) or {@code WHOLESALE}. Exactly one list is the default; it cannot be deactivated.
 */
@Entity
@Table(name = "price_list")
public class PriceList extends TenantScopedEntity {

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "name_en", nullable = false)
    private String nameEn;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Column(nullable = false, updatable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Column(name = "is_default", nullable = false)
    private boolean defaultList;

    @Column(nullable = false)
    private boolean active;

    protected PriceList() {
    }

    public PriceList(String code, String nameEn, @Nullable String nameAr, Currency currency) {
        this.code = code;
        this.currency = currency.getCurrencyCode();
        this.active = true;
        applyNames(nameEn, nameAr);
    }

    public void rename(String newNameEn, @Nullable String newNameAr) {
        applyNames(newNameEn, newNameAr);
    }

    private void applyNames(String newNameEn, @Nullable String newNameAr) {
        this.nameEn = newNameEn;
        this.nameAr = newNameAr;
    }

    /** Only an active list can become the default. */
    public void makeDefault() {
        requireActive();
        this.defaultList = true;
    }

    public void clearDefault() {
        this.defaultList = false;
    }

    public void deactivate() {
        if (defaultList) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "The default price list cannot be deactivated; make another list the default first");
        }
        this.active = false;
    }

    public void reactivate() {
        this.active = true;
    }

    public void requireActive() {
        if (!active) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The price list is inactive");
        }
    }

    public String getCode() {
        return code;
    }

    public String getNameEn() {
        return nameEn;
    }

    public @Nullable String getNameAr() {
        return nameAr;
    }

    public Currency getCurrency() {
        return Currency.getInstance(currency);
    }

    public boolean isDefaultList() {
        return defaultList;
    }

    public boolean isActive() {
        return active;
    }
}
