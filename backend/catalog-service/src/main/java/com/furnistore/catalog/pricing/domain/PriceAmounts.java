package com.furnistore.catalog.pricing.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.money.Money;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.stream.Stream;

/**
 * The amounts of one price: {@code selling} (what the till charges), optional {@code mrp} (maximum
 * retail price printed on the tag, India), optional {@code minPrice} (lowest price a salesperson may
 * give without approval) and optional {@code cost} (purchase cost, shown only to price managers and
 * finance).
 */
public record PriceAmounts(Money selling, @Nullable Money mrp, @Nullable Money minPrice, @Nullable Money cost) {

    /**
     * Rules: every amount in the list's currency (422 {@code CURRENCY_MISMATCH}), none negative, and
     * {@code minPrice ≤ selling ≤ mrp} where set (422 {@code BUSINESS_RULE_VIOLATION}).
     */
    public void validate(Currency listCurrency) {
        if (all().anyMatch(amount -> !amount.currency().equals(listCurrency))) {
            throw new DomainException(CommonErrorCode.CURRENCY_MISMATCH,
                    "Prices in this list are in " + listCurrency.getCurrencyCode());
        }
        List<String> problems = new ArrayList<>();
        if (all().anyMatch(Money::isNegative)) {
            problems.add("amounts cannot be negative");
        }
        if (minPrice != null && minPrice.isGreaterThan(selling)) {
            problems.add("the minimum price cannot be above the selling price");
        }
        if (mrp != null && selling.isGreaterThan(mrp)) {
            problems.add("the selling price cannot be above the MRP");
        }
        if (!problems.isEmpty()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, String.join("; ", problems));
        }
    }

    private Stream<Money> all() {
        return Stream.of(selling, mrp, minPrice, cost).filter(amount -> amount != null);
    }
}
