package com.furnistore.catalog.media.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * A product photo in object storage. The object key is built by the service
 * ({@code tenants/<tenant>/products/<product>/images/<id>.<ext>}), never from the uploaded file name.
 * Optionally shows one variant (e.g. the grey velvet one).
 */
@Entity
@Table(name = "product_image")
public class ProductImage extends TenantScopedEntity {

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "variant_id")
    private @Nullable UUID variantId;

    @Column(name = "object_key", nullable = false, updatable = false)
    private String objectKey;

    @Column(name = "content_type", nullable = false, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    @Column(name = "alt_en")
    private @Nullable String altEn;

    @Column(name = "alt_ar")
    private @Nullable String altAr;

    protected ProductImage() {
    }

    public ProductImage(UUID productId, @Nullable UUID variantId, String objectKey, String contentType, long sizeBytes,
                        int sortOrder, boolean primary, @Nullable String altEn, @Nullable String altAr) {
        this.productId = productId;
        this.variantId = variantId;
        this.objectKey = objectKey;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.sortOrder = sortOrder;
        this.primary = primary;
        this.altEn = altEn;
        this.altAr = altAr;
    }

    public void describe(@Nullable UUID newVariantId, int newSortOrder, @Nullable String newAltEn, @Nullable String newAltAr) {
        this.variantId = newVariantId;
        this.sortOrder = newSortOrder;
        this.altEn = newAltEn;
        this.altAr = newAltAr;
    }

    public void makePrimary(boolean isPrimary) {
        this.primary = isPrimary;
    }

    public UUID getProductId() {
        return productId;
    }

    public @Nullable UUID getVariantId() {
        return variantId;
    }

    public String getObjectKey() {
        return objectKey;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isPrimary() {
        return primary;
    }

    public @Nullable String getAltEn() {
        return altEn;
    }

    public @Nullable String getAltAr() {
        return altAr;
    }
}
