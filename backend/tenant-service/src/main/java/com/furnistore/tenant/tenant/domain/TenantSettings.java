package com.furnistore.tenant.tenant.domain;

import com.furnistore.commons.core.money.Money;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;

/** Tenant-wide settings (one row per tenant). Country and currency live on the tenant and never change. */
@Entity
@Table(name = "tenant_settings")
public class TenantSettings extends TenantScopedEntity {

    @Column(nullable = false)
    private String timezone;

    @Column(name = "default_locale", nullable = false)
    private String defaultLocale;

    @Column(name = "tax_registration_number")
    private @Nullable String taxRegistrationNumber;

    @Column(name = "invoice_prefix", nullable = false)
    private String invoicePrefix;

    @Column(name = "allow_negative_stock", nullable = false)
    private boolean allowNegativeStock;

    @Column(name = "adjustment_approval_amount", precision = 19, scale = 4)
    private @Nullable BigDecimal adjustmentApprovalAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "adjustment_approval_currency", length = 3)
    private @Nullable String adjustmentApprovalCurrency;

    @Column(name = "discount_approval_percent", precision = 5, scale = 2)
    private @Nullable BigDecimal discountApprovalPercent;

    @Column(name = "logo_object_key")
    private @Nullable String logoObjectKey;

    protected TenantSettings() {
    }

    /** Defaults for a new tenant of {@code country}. */
    public TenantSettings(Country country) {
        this.timezone = country.defaultTimezone();
        this.defaultLocale = country.defaultLocale();
        this.invoicePrefix = country.defaultInvoicePrefix();
        this.allowNegativeStock = false;
    }

    public void update(String newTimezone, String newLocale, @Nullable String newTaxRegistrationNumber,
                       String newInvoicePrefix, boolean newAllowNegativeStock, @Nullable Money adjustmentApprovalThreshold,
                       @Nullable BigDecimal newDiscountApprovalPercent) {
        this.timezone = newTimezone;
        this.defaultLocale = newLocale;
        this.taxRegistrationNumber = newTaxRegistrationNumber;
        this.invoicePrefix = newInvoicePrefix;
        this.allowNegativeStock = newAllowNegativeStock;
        this.adjustmentApprovalAmount = adjustmentApprovalThreshold == null ? null : adjustmentApprovalThreshold.amount();
        this.adjustmentApprovalCurrency = adjustmentApprovalThreshold == null
                ? null : adjustmentApprovalThreshold.currency().getCurrencyCode();
        this.discountApprovalPercent = newDiscountApprovalPercent;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getDefaultLocale() {
        return defaultLocale;
    }

    public @Nullable String getTaxRegistrationNumber() {
        return taxRegistrationNumber;
    }

    public String getInvoicePrefix() {
        return invoicePrefix;
    }

    public boolean isAllowNegativeStock() {
        return allowNegativeStock;
    }

    public Optional<Money> getAdjustmentApprovalThreshold() {
        return adjustmentApprovalAmount == null || adjustmentApprovalCurrency == null
                ? Optional.empty()
                : Optional.of(Money.of(adjustmentApprovalAmount, Currency.getInstance(adjustmentApprovalCurrency)));
    }

    public @Nullable BigDecimal getDiscountApprovalPercent() {
        return discountApprovalPercent;
    }

    public @Nullable String getLogoObjectKey() {
        return logoObjectKey;
    }
}
