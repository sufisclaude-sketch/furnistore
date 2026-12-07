package com.furnistore.catalog.product.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BarcodeTest {

    @Test
    void shouldAcceptValidValuesPerType() {
        assertThatCode(() -> Barcode.validate("4006381333931", BarcodeType.EAN13)).doesNotThrowAnyException();
        assertThatCode(() -> Barcode.validate("036000291452", BarcodeType.UPC_A)).doesNotThrowAnyException();
        assertThatCode(() -> Barcode.validate("2000000000015", BarcodeType.INTERNAL)).doesNotThrowAnyException();
        assertThatCode(() -> Barcode.validate("SOFA/OSLO-3S#12", BarcodeType.CODE128)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectInvalidValues() {
        assertInvalid("4006381333932", BarcodeType.EAN13);
        assertInvalid("4006381333931", BarcodeType.INTERNAL);
        assertInvalid("has space", BarcodeType.CODE128);
        assertInvalid("x".repeat(49), BarcodeType.CODE128);
    }

    @Test
    void shouldKeepPrimaryFlag() {
        Barcode barcode = new Barcode(UUID.randomUUID(), "2000000000015", BarcodeType.INTERNAL, true);
        barcode.makePrimary(false);
        assertThat(barcode.isPrimary()).isFalse();
    }

    private static void assertInvalid(String value, BarcodeType type) {
        assertThatThrownBy(() -> Barcode.validate(value, type))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
    }
}
