package com.furnistore.catalog.product.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GtinTest {

    @Test
    void shouldAcceptValidEan13AndUpcA() {
        assertThat(Gtin.isValid("4006381333931", 13)).isTrue();
        assertThat(Gtin.isValid("036000291452", 12)).isTrue();
    }

    @Test
    void shouldRejectWrongCheckDigitLengthOrCharacters() {
        assertThat(Gtin.isValid("4006381333932", 13)).isFalse();
        assertThat(Gtin.isValid("400638133393", 13)).isFalse();
        assertThat(Gtin.isValid("40063813339A1", 13)).isFalse();
        assertThat(Gtin.isValid("036000291452", 13)).isFalse();
    }

    @Test
    void shouldGenerateInternalEan13InTheInStoreRange() {
        assertThat(Gtin.internalEan13(1)).isEqualTo("2000000000015");
        assertThat(Gtin.internalEan13(Gtin.MAX_INTERNAL)).startsWith("20").hasSize(13);
        for (long n = 1; n < 500; n += 7) {
            String code = Gtin.internalEan13(n);
            assertThat(Gtin.isValid(code, 13)).as(code).isTrue();
            assertThat(code).startsWith(Gtin.INTERNAL_PREFIX);
        }
    }

    @Test
    void shouldRefuseInternalNumbersOutOfRange() {
        assertThatThrownBy(() -> Gtin.internalEan13(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Gtin.internalEan13(Gtin.MAX_INTERNAL + 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
