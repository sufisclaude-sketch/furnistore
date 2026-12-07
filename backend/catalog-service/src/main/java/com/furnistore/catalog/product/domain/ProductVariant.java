package com.furnistore.catalog.product.domain;

import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * A sellable, stockable version of a product (a SKU), told apart by its options, e.g. fabric VELVET,
 * colour GREY. The SKU is fixed once created. Inventory tracks it per unit ({@code SERIALIZED}) or by
 * count ({@code QUANTITY}); the mode is fixed once stock has moved ({@code trackingModeLocked}).
 */
@Entity
@Table(name = "product_variant")
public class ProductVariant extends TenantScopedEntity {

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(nullable = false, updatable = false)
    private String sku;

    @Column(nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "cast(? as jsonb)")
    private String options;

    @Column(name = "options_key", nullable = false)
    private String optionsKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "tracking_mode", nullable = false)
    private TrackingMode trackingMode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Uom uom;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VariantStatus status;

    @Column(name = "tracking_mode_locked", nullable = false)
    private boolean trackingModeLocked;

    protected ProductVariant() {
    }

    /** {@code options} already checked and sorted by the product's category rules. */
    public ProductVariant(UUID productId, String sku, JsonNode options, TrackingMode trackingMode, Uom uom) {
        this.productId = productId;
        this.sku = sku;
        this.status = VariantStatus.ACTIVE;
        this.trackingMode = trackingMode;
        apply(options, trackingMode, uom);
    }

    public void update(JsonNode newOptions, TrackingMode newTrackingMode, Uom newUom) {
        if (newTrackingMode != trackingMode && trackingModeLocked) {
            throw new DomainException(CatalogErrorCode.TRACKING_MODE_LOCKED,
                    "Stock of this SKU has moved, so its tracking mode cannot change");
        }
        apply(newOptions, newTrackingMode, newUom);
    }

    private void apply(JsonNode newOptions, TrackingMode newTrackingMode, Uom newUom) {
        this.options = Json.write(newOptions);
        this.optionsKey = keyOf(newOptions);
        this.trackingMode = newTrackingMode;
        this.uom = newUom;
    }

    /** The options' canonical text (keys sorted by the rules), unique per product. */
    public static String keyOf(JsonNode options) {
        return Json.write(options);
    }

    public void discontinue() {
        this.status = VariantStatus.DISCONTINUED;
    }

    public void reactivate() {
        this.status = VariantStatus.ACTIVE;
    }

    public boolean isActive() {
        return status == VariantStatus.ACTIVE;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public JsonNode getOptions() {
        return Json.read(options);
    }

    public String getOptionsKey() {
        return optionsKey;
    }

    public TrackingMode getTrackingMode() {
        return trackingMode;
    }

    public Uom getUom() {
        return uom;
    }

    public VariantStatus getStatus() {
        return status;
    }

    public boolean isTrackingModeLocked() {
        return trackingModeLocked;
    }
}
