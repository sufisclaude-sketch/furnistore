package com.furnistore.catalog.product.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;
import java.util.regex.Pattern;

/** A barcode printed on (or for) a variant; unique in the tenant. One of a variant's barcodes is primary. */
@Entity
@Table(name = "barcode")
public class Barcode extends TenantScopedEntity {

    private static final Pattern CODE128 = Pattern.compile("^[\\x21-\\x7E]{1,48}$");

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false)
    private String value;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private BarcodeType type;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    protected Barcode() {
    }

    public Barcode(UUID variantId, String value, BarcodeType type, boolean primary) {
        validate(value, type);
        this.variantId = variantId;
        this.value = value;
        this.type = type;
        this.primary = primary;
    }

    /** EAN-13 and UPC-A need a correct check digit; INTERNAL is an EAN-13 from the in-store range; CODE128 is printable ASCII. */
    public static void validate(String value, BarcodeType type) {
        boolean valid = switch (type) {
            case EAN13 -> Gtin.isValid(value, 13);
            case UPC_A -> Gtin.isValid(value, 12);
            case INTERNAL -> Gtin.isValid(value, 13) && value.startsWith(Gtin.INTERNAL_PREFIX);
            case CODE128 -> CODE128.matcher(value).matches();
        };
        if (!valid) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, switch (type) {
                case EAN13 -> "An EAN-13 has 13 digits with a correct check digit";
                case UPC_A -> "A UPC-A has 12 digits with a correct check digit";
                case INTERNAL -> "An internal barcode is an EAN-13 starting with " + Gtin.INTERNAL_PREFIX;
                case CODE128 -> "A Code 128 value has 1 to 48 printable characters without spaces";
            });
        }
    }

    public void makePrimary(boolean isPrimary) {
        this.primary = isPrimary;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public String getValue() {
        return value;
    }

    public BarcodeType getType() {
        return type;
    }

    public boolean isPrimary() {
        return primary;
    }
}
