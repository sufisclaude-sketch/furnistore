package com.furnistore.commons.core.money;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * An exact amount of money in one currency (ADR-0006).
 *
 * <ul>
 *   <li>The amount is always held at {@value #SCALE} decimal places, matching {@code numeric(19,4)} in the database.</li>
 *   <li>Arithmetic is only allowed between amounts of the same currency.</li>
 *   <li>Rounding to the currency's minor unit (e.g. 2 decimals for SAR and INR) is explicit,
 *       via {@link #roundToMinorUnit(RoundingMode)}; nothing rounds silently.</li>
 *   <li>On the wire the amount is a JSON string so JavaScript and Dart clients do not lose precision.</li>
 * </ul>
 */
@Schema(name = "Money", description = "Exact amount in one currency. Amount is a decimal string with up to 4 decimals.")
public record Money(
        @Schema(description = "Decimal amount as a string, 4 decimal places", example = "1499.5000", type = "string")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        BigDecimal amount,
        @Schema(description = "ISO 4217 currency code", example = "SAR", type = "string")
        Currency currency) implements Comparable<Money> {

    /** Number of decimal places every amount is stored with. */
    public static final int SCALE = 4;

    /** Largest absolute value that fits {@code numeric(19,4)}: 15 integer digits. */
    private static final BigDecimal MAX_ABS = new BigDecimal("999999999999999.9999");

    public Money {
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
        if (amount.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException(
                    "amount " + amount.toPlainString() + " has more than " + SCALE + " decimal places");
        }
        amount = amount.setScale(SCALE, RoundingMode.UNNECESSARY);
        if (amount.abs().compareTo(MAX_ABS) > 0) {
            throw new IllegalArgumentException("amount " + amount.toPlainString() + " exceeds numeric(19,4)");
        }
    }

    public static Money of(BigDecimal amount, Currency currency) {
        return new Money(amount, currency);
    }

    public static Money of(String amount, String currencyCode) {
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currencyCode, "currencyCode must not be null");
        return new Money(new BigDecimal(amount), Currency.getInstance(currencyCode));
    }

    public static Money zero(Currency currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    /**
     * Multiplies by a quantity or rate (e.g. 2.5 metres, or 0.15 for 15% VAT) and rounds the result
     * back to {@value #SCALE} decimals with the given mode.
     */
    public Money times(BigDecimal factor, RoundingMode roundingMode) {
        Objects.requireNonNull(factor, "factor must not be null");
        Objects.requireNonNull(roundingMode, "roundingMode must not be null");
        return new Money(amount.multiply(factor).setScale(SCALE, roundingMode), currency);
    }

    public Money negate() {
        return new Money(amount.negate(), currency);
    }

    /**
     * Rounds to the currency's minor unit (SAR/INR: 2, KWD: 3, JPY: 0) and keeps the result at
     * {@value #SCALE} decimals, e.g. SAR 12.3450 with HALF_UP becomes SAR 12.3500.
     */
    public Money roundToMinorUnit(RoundingMode roundingMode) {
        Objects.requireNonNull(roundingMode, "roundingMode must not be null");
        int minorDigits = Math.max(currency.getDefaultFractionDigits(), 0);
        return new Money(amount.setScale(minorDigits, roundingMode), currency);
    }

    @JsonIgnore
    public boolean isZero() {
        return amount.signum() == 0;
    }

    @JsonIgnore
    public boolean isNegative() {
        return amount.signum() < 0;
    }

    public boolean isGreaterThan(Money other) {
        return compareTo(other) > 0;
    }

    public boolean isLessThan(Money other) {
        return compareTo(other) < 0;
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount);
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        if (!currency.equals(other.currency)) {
            throw new CurrencyMismatchException(currency, other.currency);
        }
    }

    @Override
    public String toString() {
        return currency.getCurrencyCode() + " " + amount.toPlainString();
    }
}
