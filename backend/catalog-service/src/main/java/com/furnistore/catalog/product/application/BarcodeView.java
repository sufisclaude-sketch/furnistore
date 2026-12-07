package com.furnistore.catalog.product.application;

import com.furnistore.catalog.product.domain.Barcode;
import com.furnistore.catalog.product.domain.BarcodeType;

import java.util.UUID;

public record BarcodeView(UUID id, String value, BarcodeType type, boolean primary) {

    static BarcodeView of(Barcode barcode) {
        return new BarcodeView(barcode.getId(), barcode.getValue(), barcode.getType(), barcode.isPrimary());
    }
}
