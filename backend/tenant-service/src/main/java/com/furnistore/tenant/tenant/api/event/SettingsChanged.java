package com.furnistore.tenant.tenant.api.event;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.core.money.Money;
import com.furnistore.commons.messaging.IntegrationEvent;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Topic {@code furnistore.tenant.settings.v1}: the tenant's settings after a change. Inventory uses
 * the negative-stock policy and adjustment threshold, billing the invoice prefix, tax number and
 * discount threshold.
 */
public record SettingsChanged(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        String timezone,
        String defaultLocale,
        @Nullable String taxRegistrationNumber,
        String invoicePrefix,
        boolean allowNegativeStock,
        @Nullable Money adjustmentApprovalThreshold,
        @Nullable BigDecimal discountApprovalPercent) implements IntegrationEvent {

    public static final String TOPIC = "furnistore.tenant.settings.v1";

    public static SettingsChanged now(UUID tenantId, String timezone, String defaultLocale,
                                      @Nullable String taxRegistrationNumber, String invoicePrefix,
                                      boolean allowNegativeStock, @Nullable Money adjustmentApprovalThreshold,
                                      @Nullable BigDecimal discountApprovalPercent) {
        return new SettingsChanged(UuidV7.next(), tenantId, Instant.now(), timezone, defaultLocale,
                taxRegistrationNumber, invoicePrefix, allowNegativeStock, adjustmentApprovalThreshold,
                discountApprovalPercent);
    }

    @Override
    public UUID aggregateId() {
        return tenantId;
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String type() {
        return "com.furnistore.tenant.settings.changed.v1";
    }
}
