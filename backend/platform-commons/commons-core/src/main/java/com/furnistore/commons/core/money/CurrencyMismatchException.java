package com.furnistore.commons.core.money;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;

import java.util.Currency;

/** Thrown when two {@link Money} values with different currencies are combined. */
public final class CurrencyMismatchException extends DomainException {

    public CurrencyMismatchException(Currency left, Currency right) {
        super(CommonErrorCode.CURRENCY_MISMATCH,
                "Cannot combine amounts in " + left.getCurrencyCode() + " and " + right.getCurrencyCode());
    }
}
