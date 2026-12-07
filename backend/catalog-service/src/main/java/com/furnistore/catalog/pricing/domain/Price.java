package com.furnistore.catalog.pricing.domain;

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
import java.util.UUID;

/**
 * The price of one variant in one list, changed in place; earlier prices are in the audit log and in
 * the {@code PriceChanged} events.
 */
@Entity
@Table(name = "price")
public class Price extends TenantScopedEntity {

    @Column(name = "price_list_id", nullable = false, updatable = false)
    private UUID priceListId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Column(precision = 19, scale = 4)
    private @Nullable BigDecimal cost;

    @Column(precision = 19, scale = 4)
    private @Nullable BigDecimal mrp;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal selling;

    @Column(name = "min_price", precision = 19, scale = 4)
    private @Nullable BigDecimal minPrice;

    protected Price() {
    }

    public Price(UUID priceListId, UUID variantId, Currency currency, PriceAmounts amounts) {
        this.priceListId = priceListId;
        this.variantId = variantId;
        this.currency = currency.getCurrencyCode();
        apply(amounts);
    }

    public void set(PriceAmounts amounts) {
        apply(amounts);
    }

    private void apply(PriceAmounts amounts) {
        amounts.validate(Currency.getInstance(currency));
        this.selling = amounts.selling().amount();
        this.mrp = amount(amounts.mrp());
        this.minPrice = amount(amounts.minPrice());
        this.cost = amount(amounts.cost());
    }

    /** True if the amounts differ from the stored ones (an unchanged price publishes no event). */
    public boolean differsFrom(PriceAmounts amounts) {
        return !amounts.equals(getAmounts());
    }

    private static @Nullable BigDecimal amount(@Nullable Money money) {
        return money == null ? null : money.amount();
    }

    private @Nullable Money money(@Nullable BigDecimal amount) {
        return amount == null ? null : Money.of(amount, getCurrency());
    }

    public UUID getPriceListId() {
        return priceListId;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public Currency getCurrency() {
        return Currency.getInstance(currency);
    }

    public PriceAmounts getAmounts() {
        return new PriceAmounts(Money.of(selling, getCurrency()), money(mrp), money(minPrice), money(cost));
    }
}
