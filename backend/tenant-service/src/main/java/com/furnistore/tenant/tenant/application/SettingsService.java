package com.furnistore.tenant.tenant.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.core.money.Money;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.tenant.api.event.SettingsChanged;
import com.furnistore.tenant.tenant.domain.Country;
import com.furnistore.tenant.tenant.domain.TenantSettings;
import com.furnistore.tenant.tenant.domain.TenantSettingsRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.ZoneId;

/** Tenant settings (timezone, locale, tax registration, invoice prefix, stock and approval policies). */
@Service
public class SettingsService {

    private final TenantSettingsRepository settings;
    private final TenantService tenants;
    private final ApplicationEventPublisher events;

    public SettingsService(TenantSettingsRepository settings, TenantService tenants, ApplicationEventPublisher events) {
        this.settings = settings;
        this.tenants = tenants;
        this.events = events;
    }

    public record SettingsView(String timezone, String defaultLocale, @Nullable String taxRegistrationNumber,
                               String invoicePrefix, boolean allowNegativeStock,
                               @Nullable Money adjustmentApprovalThreshold, @Nullable BigDecimal discountApprovalPercent,
                               boolean hasLogo, long version) {

        static SettingsView of(TenantSettings settings) {
            return new SettingsView(settings.getTimezone(), settings.getDefaultLocale(),
                    settings.getTaxRegistrationNumber(), settings.getInvoicePrefix(), settings.isAllowNegativeStock(),
                    settings.getAdjustmentApprovalThreshold().orElse(null), settings.getDiscountApprovalPercent(),
                    settings.getLogoObjectKey() != null, settings.getVersion());
        }
    }

    public record SettingsUpdate(String timezone, String defaultLocale, @Nullable String taxRegistrationNumber,
                                 String invoicePrefix, boolean allowNegativeStock,
                                 @Nullable Money adjustmentApprovalThreshold,
                                 @Nullable BigDecimal discountApprovalPercent, long version) {
    }

    @Transactional(readOnly = true)
    public SettingsView get() {
        return SettingsView.of(require());
    }

    @Transactional
    public SettingsView update(SettingsUpdate update) {
        TenantSettings current = require();
        if (current.getVersion() != update.version()) {
            throw new DomainException(CommonErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed the settings. Reload them and try again.");
        }
        validateTimezone(update.timezone());
        Money threshold = update.adjustmentApprovalThreshold();
        if (threshold != null && !threshold.currency().getCurrencyCode().equals(tenants.current().currency())) {
            throw new DomainException(CommonErrorCode.CURRENCY_MISMATCH,
                    "The approval threshold must be in the tenant's currency " + tenants.current().currency());
        }
        current.update(update.timezone(), update.defaultLocale(), blankToNull(update.taxRegistrationNumber()),
                update.invoicePrefix(), update.allowNegativeStock(), threshold, update.discountApprovalPercent());
        TenantSettings saved = settings.saveAndFlush(current);
        publish(saved);
        return SettingsView.of(saved);
    }

    /** Onboarding: default settings for the tenant's country (no-op if they exist). */
    @Transactional
    public SettingsView initialize(Country country) {
        return settings.findFirstByOrderByCreatedAtAsc().map(SettingsView::of).orElseGet(() -> {
            TenantSettings created = settings.saveAndFlush(new TenantSettings(country));
            publish(created);
            return SettingsView.of(created);
        });
    }

    private void publish(TenantSettings saved) {
        events.publishEvent(SettingsChanged.now(TenantContext.require().tenantId(), saved.getTimezone(),
                saved.getDefaultLocale(), saved.getTaxRegistrationNumber(), saved.getInvoicePrefix(),
                saved.isAllowNegativeStock(), saved.getAdjustmentApprovalThreshold().orElse(null),
                saved.getDiscountApprovalPercent()));
    }

    private TenantSettings require() {
        return settings.findFirstByOrderByCreatedAtAsc().orElseThrow(() -> new ResourceNotFoundException("Settings"));
    }

    static void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException e) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Unknown time zone " + timezone);
        }
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
