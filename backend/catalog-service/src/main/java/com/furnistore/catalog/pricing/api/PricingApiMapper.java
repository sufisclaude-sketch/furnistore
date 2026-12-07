package com.furnistore.catalog.pricing.api;

import com.furnistore.catalog.pricing.application.PriceListView;
import com.furnistore.catalog.pricing.application.PriceView;
import com.furnistore.catalog.shared.api.CatalogApiMapperConfig;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(config = CatalogApiMapperConfig.class)
public interface PricingApiMapper {

    PricingDtos.PriceListResponse toResponse(PriceListView view);

    List<PricingDtos.PriceListResponse> toListResponses(List<PriceListView> views);

    PricingDtos.PriceResponse toResponse(PriceView view);

    List<PricingDtos.PriceResponse> toPriceResponses(List<PriceView> views);
}
