package com.furnistore.catalog.brand.api;

import com.furnistore.catalog.brand.application.BrandView;
import com.furnistore.catalog.shared.api.CatalogApiMapperConfig;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(config = CatalogApiMapperConfig.class)
interface BrandApiMapper {

    BrandDtos.BrandResponse toResponse(BrandView view);

    List<BrandDtos.BrandResponse> toResponses(List<BrandView> views);
}
