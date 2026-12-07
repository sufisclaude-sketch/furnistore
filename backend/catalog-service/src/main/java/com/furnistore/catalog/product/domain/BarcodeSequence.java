package com.furnistore.catalog.product.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** The tenant's counter for internal barcodes; read under a row lock so two requests never get the same number. */
@Entity
@Table(name = "barcode_sequence")
public class BarcodeSequence extends TenantScopedEntity {

    @Column(name = "next_value", nullable = false)
    private long nextValue;

    protected BarcodeSequence() {
    }

    public BarcodeSequence(long nextValue) {
        this.nextValue = nextValue;
    }

    /** Returns the next number and advances the counter. */
    public long take() {
        return nextValue++;
    }
}
