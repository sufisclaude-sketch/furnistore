package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.Category;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record CategoryView(UUID id, @Nullable UUID parentId, String code, String nameEn, @Nullable String nameAr,
                           int depth, int sortOrder, boolean active, long version) {

    static CategoryView of(Category category) {
        return new CategoryView(category.getId(), category.getParentId(), category.getCode(), category.getNameEn(),
                category.getNameAr(), category.getDepth(), category.getSortOrder(), category.isActive(),
                category.getVersion());
    }
}
