package com.furnistore.catalog.category.domain;

import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** An attribute a category asks for (inherited by its subcategories), optionally required. */
@Entity
@Table(name = "category_attribute")
public class CategoryAttribute extends TenantScopedEntity {

    @Column(name = "category_id", nullable = false, updatable = false)
    private UUID categoryId;

    @Column(name = "attribute_id", nullable = false, updatable = false)
    private UUID attributeId;

    @Column(nullable = false)
    private boolean required;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected CategoryAttribute() {
    }

    public CategoryAttribute(UUID categoryId, UUID attributeId, boolean required, int sortOrder) {
        this.categoryId = categoryId;
        this.attributeId = attributeId;
        this.required = required;
        this.sortOrder = sortOrder;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public UUID getAttributeId() {
        return attributeId;
    }

    public boolean isRequired() {
        return required;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
