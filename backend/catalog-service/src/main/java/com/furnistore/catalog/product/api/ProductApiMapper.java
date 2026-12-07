package com.furnistore.catalog.product.api;

import com.furnistore.catalog.product.application.BarcodeView;
import com.furnistore.catalog.product.application.ProductSummary;
import com.furnistore.catalog.product.application.ProductView;
import com.furnistore.catalog.product.application.VariantView;
import com.furnistore.catalog.shared.api.ApiJson;
import com.furnistore.catalog.shared.api.CatalogApiMapperConfig;
import org.mapstruct.Mapper;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

@Mapper(config = CatalogApiMapperConfig.class)
public interface ProductApiMapper {

    ProductDtos.ProductResponse toResponse(ProductView view);

    ProductDtos.ProductSummaryResponse toResponse(ProductSummary summary);

    ProductDtos.VariantResponse toResponse(VariantView view);

    List<ProductDtos.VariantResponse> toVariantResponses(List<VariantView> views);

    ProductDtos.BarcodeResponse toResponse(BarcodeView view);

    default Map<String, Object> toMap(JsonNode node) {
        return ApiJson.toMap(node);
    }
}
