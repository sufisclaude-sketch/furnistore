package com.furnistore.catalog.category.api;

import com.furnistore.catalog.category.application.AttributeView;
import com.furnistore.catalog.category.application.CategoryNode;
import com.furnistore.catalog.category.application.CategoryView;
import com.furnistore.catalog.category.application.EffectiveAttribute;
import com.furnistore.catalog.category.domain.AllowedValue;
import com.furnistore.catalog.shared.api.CatalogApiMapperConfig;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(config = CatalogApiMapperConfig.class)
interface CategoryApiMapper {

    CategoryDtos.CategoryResponse toResponse(CategoryView view);

    CategoryDtos.CategoryNodeResponse toResponse(CategoryNode node);

    List<CategoryDtos.CategoryNodeResponse> toNodeResponses(List<CategoryNode> nodes);

    CategoryDtos.AttributeResponse toResponse(AttributeView view);

    List<CategoryDtos.AttributeResponse> toAttributeResponses(List<AttributeView> views);

    CategoryDtos.AllowedValueDto toDto(AllowedValue value);

    CategoryDtos.EffectiveAttributeResponse toResponse(EffectiveAttribute attribute);

    List<CategoryDtos.EffectiveAttributeResponse> toEffectiveResponses(List<EffectiveAttribute> attributes);
}
