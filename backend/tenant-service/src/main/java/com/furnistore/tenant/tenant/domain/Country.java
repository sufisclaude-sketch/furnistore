package com.furnistore.tenant.tenant.domain;

import java.util.Currency;

/**
 * Countries FurniStore runs in. The country fixes currency, tax regime and e-invoicing (ADR-0007),
 * so it is chosen at onboarding and never changes. Each new country is a plug-in.
 */
public enum Country {

    SA("SAR", "Asia/Riyadh", "ar", "INV"),
    IN("INR", "Asia/Kolkata", "en", "INV");

    private final String currencyCode;
    private final String defaultTimezone;
    private final String defaultLocale;
    private final String defaultInvoicePrefix;

    Country(String currencyCode, String defaultTimezone, String defaultLocale, String defaultInvoicePrefix) {
        this.currencyCode = currencyCode;
        this.defaultTimezone = defaultTimezone;
        this.defaultLocale = defaultLocale;
        this.defaultInvoicePrefix = defaultInvoicePrefix;
    }

    public Currency currency() {
        return Currency.getInstance(currencyCode);
    }

    public String defaultTimezone() {
        return defaultTimezone;
    }

    public String defaultLocale() {
        return defaultLocale;
    }

    public String defaultInvoicePrefix() {
        return defaultInvoicePrefix;
    }

    /** India needs the GST state code of every branch (place of supply: CGST+SGST vs IGST). */
    public boolean requiresStateCode() {
        return this == IN;
    }
}
