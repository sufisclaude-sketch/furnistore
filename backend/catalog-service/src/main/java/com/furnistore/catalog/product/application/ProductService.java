package com.furnistore.catalog.product.application;

import com.furnistore.catalog.brand.application.BrandService;
import com.furnistore.catalog.brand.application.BrandView;
import com.furnistore.catalog.category.application.AttributeRules;
import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.category.application.CategoryView;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.product.api.event.ProductChanged;
import com.furnistore.catalog.product.api.event.VariantChanged;
import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductDetails;
import com.furnistore.catalog.product.domain.ProductRepository;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.catalog.product.domain.ProductVariant;
import com.furnistore.catalog.product.domain.ProductVariantRepository;
import com.furnistore.catalog.product.domain.TaxCategory;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.tenancy.application.CatalogTenants;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Products: what customers know ("Oslo 3-seater sofa"), with names, category, brand, tax data and attributes. */
@Service
public class ProductService {

    public record ProductCommand(String code, String nameEn, @Nullable String nameAr, @Nullable String descriptionEn,
                                 @Nullable String descriptionAr, UUID categoryId, @Nullable UUID brandId,
                                 TaxCategory taxCategory, @Nullable String hsnSacCode, Map<String, JsonNode> attributes,
                                 @Nullable Long version) {
    }

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final CategoryService categories;
    private final BrandService brands;
    private final CatalogTenants tenants;
    private final ProductSearch search;
    private final ProductEvents events;

    ProductService(ProductRepository products, ProductVariantRepository variants, CategoryService categories,
                   BrandService brands, CatalogTenants tenants, ProductSearch search, ProductEvents events) {
        this.products = products;
        this.variants = variants;
        this.categories = categories;
        this.brands = brands;
        this.tenants = tenants;
        this.search = search;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public ProductView get(UUID id) {
        return ProductView.of(load(id));
    }

    /** Product search; see {@link ProductQuery}. Page size at most 200. */
    @Transactional(readOnly = true)
    public Page<ProductSummary> search(ProductQuery query, Pageable pageable) {
        String categoryPath = query.categoryId() == null ? null : categories.pathOf(query.categoryId());
        Page<UUID> ids = search.products(query, categoryPath, pageable);
        Map<UUID, Product> found = products.findByIdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<UUID, CategoryView> categoryViews = categories.views(found.values().stream()
                .map(Product::getCategoryId).collect(Collectors.toSet()));
        Map<UUID, BrandView> brandViews = brands.views(found.values().stream()
                .map(Product::getBrandId).filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<UUID, Long> activeVariants = ids.isEmpty() ? Map.of() : variants.findByProductIdIn(ids.getContent()).stream()
                .filter(ProductVariant::isActive)
                .collect(Collectors.groupingBy(ProductVariant::getProductId, Collectors.counting()));
        return ids.map(id -> {
            Product product = found.get(id);
            CategoryView category = categoryViews.get(product.getCategoryId());
            BrandView brand = product.getBrandId() == null ? null : brandViews.get(product.getBrandId());
            return new ProductSummary(product.getId(), product.getCode(), product.getNameEn(), product.getNameAr(),
                    product.getCategoryId(), category.nameEn(), category.nameAr(), product.getBrandId(),
                    brand == null ? null : brand.nameEn(), brand == null ? null : brand.nameAr(), product.getStatus(),
                    activeVariants.getOrDefault(id, 0L).intValue(), product.getUpdatedAt(), product.getVersion());
        });
    }

    /** A new product starts as {@code DRAFT}: add variants (and prices), then activate it. */
    @Transactional
    public ProductView create(ProductCommand command) {
        tenants.current();
        if (products.findByCode(command.code()).isPresent()) {
            throw new DomainException(CatalogErrorCode.DUPLICATE_CODE, "A product with code " + command.code() + " exists");
        }
        Product product = products.saveAndFlush(new Product(command.code(), details(command, null)));
        search.refreshProduct(product.getId());
        events.product(product, ProductChanged.Change.CREATED);
        return ProductView.of(product);
    }

    /**
     * Changes names, category, brand, tax data and attributes (the code is fixed). Moving to another
     * category re-checks attributes and every variant's options against the new category; an active
     * product must stay complete.
     */
    @Transactional
    public ProductView update(UUID id, ProductCommand command) {
        Product product = load(id);
        Versions.require(product.getVersion(), command.version());
        if (!product.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A product code cannot be changed");
        }
        boolean moved = !product.getCategoryId().equals(command.categoryId());
        product.update(details(command, product));
        List<ProductVariant> own = variants.findByProductIdOrderBySkuAsc(id);
        AttributeRules rules = categories.rules(product.getCategoryId());
        if (moved) {
            own.forEach(variant -> requireCompleteOptions(rules, rules.normalize(variant.getOptions(), AttributeLevel.VARIANT)));
        }
        if (product.getStatus() == ProductStatus.ACTIVE) {
            requireComplete(product, own, rules);
        }
        products.saveAndFlush(product);
        search.refreshProduct(id);
        events.product(product, ProductChanged.Change.UPDATED);
        events.variants(own, product, VariantChanged.Change.UPDATED);
        return ProductView.of(product);
    }

    /**
     * Puts the product on sale. Needs at least one active variant, every required attribute of its
     * category, and in India an HSN/SAC code (422 listing what is missing).
     */
    @Transactional
    public ProductView activate(UUID id) {
        Product product = load(id);
        if (product.getStatus() != ProductStatus.DRAFT) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT_STATE, "Only a draft product can be activated");
        }
        List<ProductVariant> own = variants.findByProductIdOrderBySkuAsc(id);
        requireComplete(product, own, categories.rules(product.getCategoryId()));
        product.activate();
        products.saveAndFlush(product);
        events.product(product, ProductChanged.Change.ACTIVATED);
        events.variants(own, product, VariantChanged.Change.UPDATED);
        return ProductView.of(product);
    }

    /** Takes the product and all its variants off sale (they no longer count against the SKU limit). */
    @Transactional
    public ProductView discontinue(UUID id) {
        Product product = load(id);
        product.discontinue();
        List<ProductVariant> stopped = variants.findByProductIdOrderBySkuAsc(id).stream()
                .filter(ProductVariant::isActive).toList();
        stopped.forEach(ProductVariant::discontinue);
        variants.saveAllAndFlush(stopped);
        products.saveAndFlush(product);
        events.product(product, ProductChanged.Change.DISCONTINUED);
        events.variants(stopped, product, VariantChanged.Change.DISCONTINUED);
        return ProductView.of(product);
    }

    /** Back to {@code DRAFT}; reactivate the variants wanted, then activate the product again. */
    @Transactional
    public ProductView reactivate(UUID id) {
        Product product = load(id);
        product.reactivate();
        products.saveAndFlush(product);
        events.product(product, ProductChanged.Change.REACTIVATED);
        return ProductView.of(product);
    }

    private ProductDetails details(ProductCommand command, @Nullable Product existing) {
        if (existing == null || !existing.getCategoryId().equals(command.categoryId())) {
            categories.requireActive(command.categoryId());
        }
        if (command.brandId() != null && (existing == null || !command.brandId().equals(existing.getBrandId()))) {
            brands.requireActive(command.brandId());
        }
        AttributeRules rules = categories.rules(command.categoryId());
        return new ProductDetails(command.nameEn(), command.nameAr(), command.descriptionEn(), command.descriptionAr(),
                command.categoryId(), command.brandId(), command.taxCategory(), command.hsnSacCode(),
                rules.normalize(command.attributes(), AttributeLevel.PRODUCT));
    }

    private void requireComplete(Product product, List<ProductVariant> own, AttributeRules rules) {
        List<String> issues = new ArrayList<>();
        if (own.stream().noneMatch(ProductVariant::isActive)) {
            issues.add("at least one active variant");
        }
        List<String> missing = rules.missingRequired(product.getAttributes(), AttributeLevel.PRODUCT);
        if (!missing.isEmpty()) {
            issues.add("required attributes " + String.join(", ", missing));
        }
        if (product.getHsnSacCode() == null && tenants.current().requiresHsnCode()) {
            issues.add("an HSN/SAC code (GST)");
        }
        if (!issues.isEmpty()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "The product needs " + String.join("; ", issues));
        }
    }

    static void requireCompleteOptions(AttributeRules rules, JsonNode options) {
        List<String> missing = rules.missingRequired(options, AttributeLevel.VARIANT);
        if (!missing.isEmpty()) {
            throw new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE,
                    "Variant options " + String.join(", ", missing) + " are required in this category");
        }
    }

    Product load(UUID id) {
        return products.findById(id).orElseThrow(() -> new ResourceNotFoundException("Product"));
    }
}
