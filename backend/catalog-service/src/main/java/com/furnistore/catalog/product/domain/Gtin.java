package com.furnistore.catalog.product.domain;

/**
 * GS1 check digits for EAN-13 and UPC-A, and FurniStore's internal EAN-13 numbers in the in-store
 * range (prefix {@value #INTERNAL_PREFIX}: GS1 reserves 20–29 for restricted circulation, so they never
 * collide with a manufacturer's code).
 */
public final class Gtin {

    public static final String INTERNAL_PREFIX = "20";
    public static final long MAX_INTERNAL = 9_999_999_999L;

    private Gtin() {
    }

    /** Check digit for the digits before it (GS1: weights 3 and 1 from the right). */
    public static int checkDigit(String body) {
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            int digit = body.charAt(body.length() - 1 - i) - '0';
            if (digit < 0 || digit > 9) {
                throw new IllegalArgumentException("Not a digit string");
            }
            sum += digit * (i % 2 == 0 ? 3 : 1);
        }
        return (10 - sum % 10) % 10;
    }

    /** True if {@code code} has {@code length} digits and a correct check digit. */
    public static boolean isValid(String code, int length) {
        if (code.length() != length || !code.chars().allMatch(Character::isDigit)) {
            return false;
        }
        return checkDigit(code.substring(0, length - 1)) == code.charAt(length - 1) - '0';
    }

    /** The {@code n}-th internal EAN-13: {@code 20} + 10 digits + check digit. */
    public static String internalEan13(long n) {
        if (n < 1 || n > MAX_INTERNAL) {
            throw new IllegalArgumentException("Internal barcode number out of range");
        }
        String body = INTERNAL_PREFIX + String.format("%010d", n);
        return body + checkDigit(body);
    }
}
