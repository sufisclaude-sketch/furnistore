package com.furnistore.catalog.shared.domain;

import com.furnistore.commons.core.error.ErrorCode;

/** Error codes of catalog-service (stable API: never rename or reuse). */
public enum CatalogErrorCode implements ErrorCode {

    DUPLICATE_CODE(409, "Code already in use"),
    DUPLICATE_SKU(409, "SKU already in use"),
    DUPLICATE_VARIANT(409, "A variant with these options exists"),
    DUPLICATE_BARCODE(409, "Barcode already in use"),
    INVALID_PRODUCT_STATE(409, "Not allowed in the product's current state"),
    TRACKING_MODE_LOCKED(409, "The tracking mode can no longer change"),
    IMAGE_LIMIT_REACHED(409, "The product has the maximum number of images"),
    INVALID_ATTRIBUTE(422, "Attribute value not valid for its definition"),
    TENANT_NOT_READY(503, "The tenant's catalog is being set up");

    private final int httpStatus;
    private final String title;

    CatalogErrorCode(int httpStatus, String title) {
        this.httpStatus = httpStatus;
        this.title = title;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String title() {
        return title;
    }
}
