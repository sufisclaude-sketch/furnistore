package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeRules;
import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.product.domain.Barcode;
import com.furnistore.catalog.product.domain.BarcodeRepository;
import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductRepository;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.catalog.product.domain.ProductVariant;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Builds variant views and summaries: options as labels (from the category's rules) and barcodes, primary first. */
@Component
class VariantAssembler {

    private static final Comparator<Barcode> PRIMARY_FIRST = Comparator.comparing(Barcode::isPrimary).reversed()
            .thenComparing(Barcode::getValue);

    private final BarcodeRepository barcodes;
    private final ProductRepository products;
    private final CategoryService categories;

    VariantAssembler(BarcodeRepository barcodes, ProductRepository products, CategoryService categories) {
        this.barcodes = barcodes;
        this.products = products;
        this.categories = categories;
    }

    VariantView view(ProductVariant variant, AttributeRules rules) {
        return views(List.of(variant), rules).getFirst();
    }

    /** Views of variants of one product. */
    List<VariantView> views(List<ProductVariant> variants, AttributeRules rules) {
        Map<UUID, List<Barcode>> byVariant = barcodesOf(variants);
        return variants.stream().map(variant -> new VariantView(variant.getId(), variant.getProductId(), variant.getSku(),
                        variant.getOptions(), rules.describe(variant.getOptions(), false),
                        rules.describe(variant.getOptions(), true), variant.getTrackingMode(), variant.getUom(),
                        variant.getStatus(), variant.isTrackingModeLocked(),
                        byVariant.getOrDefault(variant.getId(), List.of()).stream().map(BarcodeView::of).toList(),
                        variant.getVersion()))
                .toList();
    }

    /** Summaries of variants of any products, in the given order. */
    List<VariantSummary> summaries(List<ProductVariant> variants) {
        Map<UUID, Product> productsById = products.findByIdIn(variants.stream().map(ProductVariant::getProductId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<UUID, AttributeRules> rulesByCategory = new HashMap<>();
        Map<UUID, List<Barcode>> byVariant = barcodesOf(variants);
        return variants.stream().map(variant -> {
            Product product = productsById.get(variant.getProductId());
            AttributeRules rules = rulesByCategory.computeIfAbsent(product.getCategoryId(), categories::rules);
            return new VariantSummary(variant.getId(), product.getId(), variant.getSku(), product.getCode(),
                    product.getNameEn(), product.getNameAr(), rules.describe(variant.getOptions(), false),
                    rules.describe(variant.getOptions(), true),
                    primary(byVariant.getOrDefault(variant.getId(), List.of())), variant.getTrackingMode(),
                    variant.getUom(), sellable(variant, product));
        }).toList();
    }

    /** Barcode values of each variant, primary first. */
    Map<UUID, List<Barcode>> barcodesOf(List<ProductVariant> variants) {
        if (variants.isEmpty()) {
            return Map.of();
        }
        return barcodes.findByVariantIdIn(variants.stream().map(ProductVariant::getId).toList()).stream()
                .sorted(PRIMARY_FIRST)
                .collect(Collectors.groupingBy(Barcode::getVariantId));
    }

    static @Nullable String primary(List<Barcode> barcodes) {
        return barcodes.stream().filter(Barcode::isPrimary).map(Barcode::getValue).findFirst().orElse(null);
    }

    static boolean sellable(ProductVariant variant, Product product) {
        return variant.isActive() && product.getStatus() == ProductStatus.ACTIVE;
    }
}
