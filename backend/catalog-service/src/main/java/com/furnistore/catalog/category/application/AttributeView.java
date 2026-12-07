package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AllowedValue;
import com.furnistore.catalog.category.domain.AttributeDataType;
import com.furnistore.catalog.category.domain.AttributeDefinition;
import com.furnistore.catalog.category.domain.AttributeLevel;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

public record AttributeView(UUID id, String code, String nameEn, @Nullable String nameAr, AttributeDataType dataType,
                            AttributeLevel level, @Nullable String unit, List<AllowedValue> allowedValues,
                            boolean active, long version) {

    static AttributeView of(AttributeDefinition definition) {
        return new AttributeView(definition.getId(), definition.getCode(), definition.getNameEn(), definition.getNameAr(),
                definition.getDataType(), definition.getLevel(), definition.getUnit(), definition.getAllowedValues(),
                definition.isActive(), definition.getVersion());
    }
}
