package com.furnistore.catalog.brand.application;

import com.furnistore.catalog.brand.domain.Brand;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public record BrandView(UUID id, String code, String nameEn, @Nullable String nameAr, boolean active, long version) {

    static BrandView of(Brand brand) {
        return new BrandView(brand.getId(), brand.getCode(), brand.getNameEn(), brand.getNameAr(), brand.isActive(),
                brand.getVersion());
    }
}
