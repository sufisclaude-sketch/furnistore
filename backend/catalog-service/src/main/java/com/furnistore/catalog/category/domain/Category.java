package com.furnistore.catalog.category.domain;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * A node of the category tree, e.g. Living Room &gt; Sofas &gt; L-Shape. {@code path} lists the ids
 * from the root down to this category ({@code /<root>/<child>/<this>/}), so a subtree is one prefix
 * query. At most {@value #MAX_DEPTH} levels. Deactivated, never deleted (products refer to it).
 */
@Entity
@Table(name = "category")
public class Category extends TenantScopedEntity {

    public static final int MAX_DEPTH = 4;

    @Column(name = "parent_id")
    private @Nullable UUID parentId;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "name_en", nullable = false)
    private String nameEn;

    @Column(name = "name_ar")
    private @Nullable String nameAr;

    @Column(nullable = false)
    private String path;

    @Column(nullable = false)
    private int depth;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean active;

    protected Category() {
    }

    /** A new category; call {@link #placeUnder} once it has an id. */
    public Category(String code, String nameEn, @Nullable String nameAr, int sortOrder) {
        this.code = code;
        this.active = true;
        this.path = "/";
        this.depth = 1;
        apply(nameEn, nameAr, sortOrder);
    }

    public void update(String newNameEn, @Nullable String newNameAr, int newSortOrder) {
        apply(newNameEn, newNameAr, newSortOrder);
    }

    private void apply(String newNameEn, @Nullable String newNameAr, int newSortOrder) {
        this.nameEn = newNameEn;
        this.nameAr = newNameAr;
        this.sortOrder = newSortOrder;
    }

    /** Sets the parent ({@code null} = a root) and this category's path and depth; the id must exist. */
    public void placeUnder(@Nullable Category parent) {
        UUID id = getId();
        if (id == null) {
            throw new IllegalStateException("Save the category before placing it");
        }
        if (parent != null && (parent.getId() == null || parent.lineage().contains(id))) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "A category cannot be moved under itself or one of its subcategories");
        }
        int newDepth = parent == null ? 1 : parent.depth + 1;
        if (newDepth > MAX_DEPTH) {
            throw tooDeep();
        }
        this.parentId = parent == null ? null : parent.getId();
        this.path = (parent == null ? "/" : parent.path) + id + "/";
        this.depth = newDepth;
    }

    /** True if this category is {@code other} or lies below it. */
    public boolean isWithin(Category other) {
        return path.startsWith(other.path);
    }

    /** Ids from the root down to this category. */
    public List<UUID> lineage() {
        return Arrays.stream(path.split("/")).filter(part -> !part.isEmpty()).map(UUID::fromString).toList();
    }

    public static DomainException tooDeep() {
        return new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                "Categories can be at most " + MAX_DEPTH + " levels deep");
    }

    public void deactivate() {
        this.active = false;
    }

    public void reactivate() {
        this.active = true;
    }

    public @Nullable UUID getParentId() {
        return parentId;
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

    public String getPath() {
        return path;
    }

    public int getDepth() {
        return depth;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }
}
