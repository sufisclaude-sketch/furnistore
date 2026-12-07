package com.furnistore.catalog.pricing.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ErrorCode;
import com.furnistore.commons.core.money.Money;
import org.junit.jupiter.api.Test;

import java.util.Currency;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PriceAmountsTest {

    private static final Currency SAR = Currency.getInstance("SAR");

    private static Money sar(String amount) {
        return Money.of(amount, "SAR");
    }

    @Test
    void shouldAcceptMinNotAboveSellingNotAboveMrp() {
        assertThatCode(() -> new PriceAmounts(sar("4999"), sar("5499"), sar("4500"), sar("2800")).validate(SAR))
                .doesNotThrowAnyException();
        assertThatCode(() -> new PriceAmounts(sar("0"), null, null, null).validate(SAR)).doesNotThrowAnyException();
        assertThatCode(() -> new PriceAmounts(sar("4999"), sar("4999"), sar("4999"), null).validate(SAR))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldRejectBrokenRules() {
        assertRejected(new PriceAmounts(sar("4999"), sar("4500"), null, null), CommonErrorCode.BUSINESS_RULE_VIOLATION);
        assertRejected(new PriceAmounts(sar("4999"), null, sar("5000"), null), CommonErrorCode.BUSINESS_RULE_VIOLATION);
        assertRejected(new PriceAmounts(sar("-1"), null, null, null), CommonErrorCode.BUSINESS_RULE_VIOLATION);
        assertRejected(new PriceAmounts(sar("10"), null, null, sar("-0.01")), CommonErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void shouldRejectAnotherCurrency() {
        assertRejected(new PriceAmounts(Money.of("4999", "INR"), null, null, null), CommonErrorCode.CURRENCY_MISMATCH);
        assertRejected(new PriceAmounts(sar("4999"), null, null, Money.of("10", "USD")), CommonErrorCode.CURRENCY_MISMATCH);
    }

    @Test
    void shouldStoreAndCompareAmountsOnThePrice() {
        var amounts = new PriceAmounts(sar("4999.50"), null, sar("4500"), sar("2800"));
        Price price = new Price(UUID.randomUUID(), UUID.randomUUID(), SAR, amounts);
        assertThat(price.getAmounts()).isEqualTo(amounts);
        assertThat(price.differsFrom(new PriceAmounts(sar("4999.5000"), null, sar("4500.0"), sar("2800")))).isFalse();
        assertThat(price.differsFrom(new PriceAmounts(sar("4999.50"), null, sar("4500"), null))).isTrue();
        assertThatThrownBy(() -> price.set(new PriceAmounts(sar("1"), null, sar("2"), null)))
                .isInstanceOf(DomainException.class);
    }

    @Test
    void shouldNotDeactivateTheDefaultList() {
        PriceList list = new PriceList("RETAIL", "Retail", null, SAR);
        list.makeDefault();
        assertRejected(list::deactivate, CommonErrorCode.BUSINESS_RULE_VIOLATION);
        list.clearDefault();
        list.deactivate();
        assertRejected(list::makeDefault, CommonErrorCode.BUSINESS_RULE_VIOLATION);
    }

    private static void assertRejected(PriceAmounts amounts, ErrorCode code) {
        assertRejected(() -> amounts.validate(SAR), code);
    }

    private static void assertRejected(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
