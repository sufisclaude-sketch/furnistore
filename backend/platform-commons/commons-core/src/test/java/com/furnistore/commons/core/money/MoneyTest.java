package com.furnistore.commons.core.money;

import com.furnistore.commons.core.error.CommonErrorCode;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    private static final Currency SAR = Currency.getInstance("SAR");

    @Nested
    class Creation {

        @Test
        void shouldNormalizeAmountToFourDecimals() {
            assertThat(Money.of("1499.5", "SAR").amount()).isEqualByComparingTo("1499.5")
                    .hasToString("1499.5000");
        }

        @Test
        void shouldTreatSameValueWithDifferentScaleAsEqual() {
            assertThat(Money.of("10", "INR")).isEqualTo(Money.of("10.0000", "INR"));
        }

        @Test
        void shouldAcceptTrailingZerosBeyondFourDecimals() {
            assertThat(Money.of("1.230000", "SAR").amount()).hasToString("1.2300");
        }

        @Test
        void shouldRejectMoreThanFourSignificantDecimals() {
            assertThatThrownBy(() -> Money.of("1.23456", "SAR"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("more than 4 decimal places");
        }

        @Test
        void shouldRejectAmountsThatDoNotFitNumeric19x4() {
            assertThatThrownBy(() -> Money.of("1000000000000000", "SAR"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("numeric(19,4)");
        }

        @Test
        void shouldRejectNulls() {
            assertThatThrownBy(() -> new Money(null, SAR)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new Money(BigDecimal.ONE, null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Money.of((String) null, "SAR")).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Money.of("1", null)).isInstanceOf(NullPointerException.class);
        }

        @Test
        void shouldRejectUnknownCurrencyCode() {
            assertThatThrownBy(() -> Money.of("1", "XYZ1")).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void shouldCreateZero() {
            assertThat(Money.zero(SAR).isZero()).isTrue();
            assertThat(Money.of(BigDecimal.TEN, SAR).isZero()).isFalse();
        }
    }

    @Nested
    class Arithmetic {

        @Test
        void shouldAddAndSubtractInSameCurrency() {
            Money a = Money.of("100.10", "SAR");
            Money b = Money.of("0.0050", "SAR");
            assertThat(a.plus(b)).isEqualTo(Money.of("100.1050", "SAR"));
            assertThat(a.minus(b)).isEqualTo(Money.of("100.0950", "SAR"));
        }

        @Test
        void shouldRefuseToMixCurrencies() {
            Money sar = Money.of("1", "SAR");
            Money inr = Money.of("1", "INR");
            assertThatThrownBy(() -> sar.plus(inr))
                    .isInstanceOf(CurrencyMismatchException.class)
                    .satisfies(e -> assertThat(((CurrencyMismatchException) e).errorCode())
                            .isEqualTo(CommonErrorCode.CURRENCY_MISMATCH))
                    .hasMessage("Cannot combine amounts in SAR and INR");
            assertThatThrownBy(() -> sar.minus(inr)).isInstanceOf(CurrencyMismatchException.class);
            assertThatThrownBy(() -> sar.compareTo(inr)).isInstanceOf(CurrencyMismatchException.class);
        }

        @Test
        void shouldMultiplyByQuantityAndRoundToFourDecimals() {
            // 15% VAT on SAR 99.99 = 14.9985 exactly
            assertThat(Money.of("99.99", "SAR").times(new BigDecimal("0.15"), RoundingMode.HALF_UP))
                    .isEqualTo(Money.of("14.9985", "SAR"));
            // 2.333 m of fabric at 12.3457 = 28.8025181 -> 28.8025
            assertThat(Money.of("12.3457", "SAR").times(new BigDecimal("2.333"), RoundingMode.HALF_UP))
                    .isEqualTo(Money.of("28.8025", "SAR"));
        }

        @Test
        void shouldNegate() {
            assertThat(Money.of("5", "SAR").negate().isNegative()).isTrue();
            assertThat(Money.of("5", "SAR").isNegative()).isFalse();
        }

        @Test
        void shouldCompare() {
            Money small = Money.of("1", "SAR");
            Money big = Money.of("2", "SAR");
            assertThat(big.isGreaterThan(small)).isTrue();
            assertThat(small.isLessThan(big)).isTrue();
            assertThat(small.isGreaterThan(small)).isFalse();
        }
    }

    @Nested
    class Rounding {

        @Test
        void shouldRoundSarToTwoDecimalsHalfUp() {
            assertThat(Money.of("14.9985", "SAR").roundToMinorUnit(RoundingMode.HALF_UP))
                    .isEqualTo(Money.of("15.00", "SAR"));
            assertThat(Money.of("12.3450", "SAR").roundToMinorUnit(RoundingMode.HALF_UP).amount())
                    .hasToString("12.3500");
        }

        @Test
        void shouldRoundKwdToThreeDecimals() {
            assertThat(Money.of("1.2345", "KWD").roundToMinorUnit(RoundingMode.HALF_UP))
                    .isEqualTo(Money.of("1.235", "KWD"));
        }

        @Test
        void shouldRoundJpyToWholeUnits() {
            assertThat(Money.of("100.5", "JPY").roundToMinorUnit(RoundingMode.HALF_EVEN))
                    .isEqualTo(Money.of("100", "JPY"));
        }
    }

    @Nested
    class Json {

        private final JsonMapper mapper = JsonMapper.builder().build();

        @Test
        void shouldWriteAmountAsStringAndCurrencyAsCode() {
            String json = mapper.writeValueAsString(Money.of("1499.5", "SAR"));
            assertThat(json).isEqualTo("{\"amount\":\"1499.5000\",\"currency\":\"SAR\"}");
        }

        @Test
        void shouldReadAmountFromStringOrNumber() {
            assertThat(mapper.readValue("{\"amount\":\"10.25\",\"currency\":\"INR\"}", Money.class))
                    .isEqualTo(Money.of("10.25", "INR"));
            assertThat(mapper.readValue("{\"amount\":10.25,\"currency\":\"INR\"}", Money.class))
                    .isEqualTo(Money.of("10.25", "INR"));
        }
    }

    @Test
    void shouldPrintReadably() {
        assertThat(Money.of("7", "SAR")).hasToString("SAR 7.0000");
    }
}
