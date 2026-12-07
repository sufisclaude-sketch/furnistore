package com.furnistore.catalog.product.domain;

import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A product as customers know it, e.g. "Oslo 3-seater L-shape sofa": names, category, brand, tax data
 * and product-level attributes. What is stocked and sold are its variants (SKUs).
 * {@code DRAFT} → {@code ACTIVE} → {@code DISCONTINUED} (→ back to {@code DRAFT} to sell it again).
 */
@Entity
@Table(name = "product")
public class Product extends TenantScopedEntity {

    /** HSN (goods, 4–8 digits) or SAC (services, 6 digits) code. */
    private static final Pattern HSN_SAC = Pattern.compile("^[0-9]{4,8}$");

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "name_en", nullable = false)
    private String nameEn;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Column(name = "description_en")
    private @Nullable String descriptionEn;

    @Column(name = "description_ar")
    private @Nullable String descriptionAr;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "brand_id")
    private @Nullable UUID brandId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_category", nullable = false)
    private TaxCategory taxCategory;

    @Column(name = "hsn_sac_code")
    private @Nullable String hsnSacCode;

    @Column(nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "cast(? as jsonb)")
    private String attributes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductStatus status;

    protected Product() {
    }

    public Product(String code, ProductDetails details) {
        this.code = code;
        this.status = ProductStatus.DRAFT;
        apply(details);
    }

    public void update(ProductDetails details) {
        if (status == ProductStatus.DISCONTINUED) {
            throw stateError("A discontinued product cannot be changed; reactivate it first");
        }
        apply(details);
    }

    private void apply(ProductDetails details) {
        if (details.hsnSacCode() != null && !HSN_SAC.matcher(details.hsnSacCode()).matches()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "The HSN/SAC code must be 4 to 8 digits");
        }
        this.nameEn = details.nameEn();
        this.nameAr = details.nameAr();
        this.descriptionEn = details.descriptionEn();
        this.descriptionAr = details.descriptionAr();
        this.categoryId = details.categoryId();
        this.brandId = details.brandId();
        this.taxCategory = details.taxCategory();
        this.hsnSacCode = details.hsnSacCode();
        this.attributes = Json.write(details.attributes());
    }

    /** Puts the product on sale; the caller has checked completeness (variants, required attributes, HSN). */
    public void activate() {
        if (status != ProductStatus.DRAFT) {
            throw stateError("Only a draft product can be activated");
        }
        this.status = ProductStatus.ACTIVE;
    }

    public void discontinue() {
        if (status == ProductStatus.DISCONTINUED) {
            throw stateError("The product is already discontinued");
        }
        this.status = ProductStatus.DISCONTINUED;
    }

    /** Back to draft, to be completed and activated again. */
    public void reactivate() {
        if (status != ProductStatus.DISCONTINUED) {
            throw stateError("Only a discontinued product can be reactivated");
        }
        this.status = ProductStatus.DRAFT;
    }

    /** A discontinued product takes no new variants. */
    public void requireOpen() {
        if (status == ProductStatus.DISCONTINUED) {
            throw stateError("The product is discontinued");
        }
    }

    private static DomainException stateError(String detail) {
        return new DomainException(CatalogErrorCode.INVALID_PRODUCT_STATE, detail);
    }

    public String getCode() {
        return code;
    }

    public String getNameEn() {
        return nameEn;
    }

    public @Nullable String getNameAr() {
        return nameAr;
    }

    public @Nullable String getDescriptionEn() {
        return descriptionEn;
    }

    public @Nullable String getDescriptionAr() {
        return descriptionAr;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public @Nullable UUID getBrandId() {
        return brandId;
    }

    public TaxCategory getTaxCategory() {
        return taxCategory;
    }

    public @Nullable String getHsnSacCode() {
        return hsnSacCode;
    }

    public JsonNode getAttributes() {
        return Json.read(attributes);
    }

    public ProductStatus getStatus() {
        return status;
    }
}
