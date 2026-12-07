package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeRules;
import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.product.api.event.ProductChanged;
import com.furnistore.catalog.product.api.event.VariantChanged;
import com.furnistore.catalog.product.domain.Barcode;
import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductVariant;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.security.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Publishes {@link ProductChanged} and {@link VariantChanged} (outbox → Kafka) inside the caller's transaction. */
@Component
class ProductEvents {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final ApplicationEventPublisher publisher;
    private final VariantAssembler assembler;
    private final CategoryService categories;

    ProductEvents(ApplicationEventPublisher publisher, VariantAssembler assembler, CategoryService categories) {
        this.publisher = publisher;
        this.assembler = assembler;
        this.categories = categories;
    }

    void product(Product product, ProductChanged.Change change) {
        publisher.publishEvent(ProductChanged.now(change, tenantId(), product.getId(), product.getCode(),
                product.getNameEn(), product.getNameAr(), product.getCategoryId(), product.getBrandId(),
                product.getTaxCategory().name(), product.getHsnSacCode(),
                Json.MAPPER.convertValue(product.getAttributes(), MAP), product.getStatus().name()));
    }

    void variant(ProductVariant variant, Product product, VariantChanged.Change change) {
        variants(List.of(variant), product, change);
    }

    /** One event per variant of {@code product}. */
    void variants(Collection<ProductVariant> variants, Product product, VariantChanged.Change change) {
        if (variants.isEmpty()) {
            return;
        }
        AttributeRules rules = categories.rules(product.getCategoryId());
        List<ProductVariant> list = List.copyOf(variants);
        Map<UUID, List<Barcode>> barcodes = assembler.barcodesOf(list);
        UUID tenantId = tenantId();
        for (ProductVariant variant : list) {
            List<Barcode> own = barcodes.getOrDefault(variant.getId(), List.of());
            publisher.publishEvent(VariantChanged.now(change, tenantId, variant.getId(), product.getId(),
                    variant.getSku(), product.getCode(), product.getNameEn(), product.getNameAr(),
                    rules.describe(variant.getOptions(), false), rules.describe(variant.getOptions(), true),
                    Json.MAPPER.convertValue(variant.getOptions(), MAP), variant.getTrackingMode().name(),
                    variant.getUom().name(), own.stream().map(Barcode::getValue).toList(),
                    VariantAssembler.primary(own), product.getCategoryId(), product.getBrandId(),
                    product.getTaxCategory().name(), product.getHsnSacCode(), variant.getStatus().name(),
                    VariantAssembler.sellable(variant, product)));
        }
    }

    private static UUID tenantId() {
        return TenantContext.require().tenantId();
    }
}
