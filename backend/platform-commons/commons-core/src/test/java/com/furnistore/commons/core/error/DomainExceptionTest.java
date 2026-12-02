package com.furnistore.commons.core.error;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainExceptionTest {

    @Test
    void shouldCarryCodeAndCallerSafeDetail() {
        DomainException ex = new DomainException(CommonErrorCode.CONFLICT, "Invoice INV-RUH-000042 is already paid");

        assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.CONFLICT);
        assertThat(ex.detail()).isEqualTo("Invoice INV-RUH-000042 is already paid");
        assertThat(ex).hasMessage(ex.detail());
    }

    @Test
    void shouldKeepCauseForLoggingOnly() {
        IllegalStateException cause = new IllegalStateException("lock timeout");
        DomainException ex = new DomainException(CommonErrorCode.CONCURRENT_MODIFICATION, "Try again", cause);

        assertThat(ex.getCause()).isSameAs(cause);
        assertThat(ex.detail()).isEqualTo("Try again");
    }

    @Test
    void shouldRequireErrorCode() {
        assertThatThrownBy(() -> new DomainException(null, "x")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainException(null, "x", new RuntimeException()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldNotRevealWhetherResourceExistsElsewhere() {
        ResourceNotFoundException ex = new ResourceNotFoundException("Product");

        assertThat(ex.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
        assertThat(ex.detail()).isEqualTo("Product not found");
    }

    @ParameterizedTest
    @EnumSource(CommonErrorCode.class)
    void everyCommonCodeShouldBeStableAndMapToAnErrorStatus(CommonErrorCode code) {
        assertThat(code.code()).isEqualTo(code.name()).matches("[A-Z][A-Z_]*");
        assertThat(code.httpStatus()).isBetween(400, 599);
        assertThat(code.title()).isNotBlank();
    }

    @Test
    void codesShouldBeUnique() {
        assertThat(Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code)).doesNotHaveDuplicates();
    }
}
