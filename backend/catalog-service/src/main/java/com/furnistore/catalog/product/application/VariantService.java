package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeRules;
import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.product.api.event.VariantChanged;
import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductVariant;
import com.furnistore.catalog.product.domain.ProductVariantRepository;
import com.furnistore.catalog.product.domain.TrackingMode;
import com.furnistore.catalog.product.domain.Uom;
import com.furnistore.catalog.product.domain.VariantStatus;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.tenancy.application.CatalogTenants;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Variants (SKUs) of a product. Active variants count against the plan's SKU limit; the SKU is fixed
 * once created; the options combination is unique per product.
 */
@Service
public class VariantService {

    public record VariantCommand(String sku, Map<String, JsonNode> options, TrackingMode trackingMode, Uom uom,
                                 @Nullable Long version) {
    }

    /** SKUs: upper case letters, digits, {@code . _ -}; at most 40 characters. */
    public static final Pattern SKU = Pattern.compile("^[A-Z0-9][A-Z0-9._-]{0,39}$");
    public static final int MAX_LOOKUP = 50;

    private final ProductVariantRepository variants;
    private final ProductService products;
    private final CategoryService categories;
    private final CatalogTenants tenants;
    private final ProductSearch search;
    private final ProductEvents events;
    private final VariantAssembler assembler;

    VariantService(ProductVariantRepository variants, ProductService products, CategoryService categories,
                   CatalogTenants tenants, ProductSearch search, ProductEvents events, VariantAssembler assembler) {
        this.variants = variants;
        this.products = products;
        this.categories = categories;
        this.tenants = tenants;
        this.search = search;
        this.events = events;
        this.assembler = assembler;
    }

    @Transactional(readOnly = true)
    public List<VariantView> list(UUID productId) {
        Product product = products.load(productId);
        return assembler.views(variants.findByProductIdOrderBySkuAsc(productId), categories.rules(product.getCategoryId()));
    }

    @Transactional(readOnly = true)
    public VariantView get(UUID id) {
        ProductVariant variant = load(id);
        return assembler.view(variant, categories.rules(products.load(variant.getProductId()).getCategoryId()));
    }

    /** Adds a variant to a draft or active product; counts against the plan's SKU limit. */
    @Transactional
    public VariantView create(UUID productId, VariantCommand command) {
        Product product = products.load(productId);
        product.requireOpen();
        String sku = normalizeSku(command.sku());
        if (variants.findBySku(sku).isPresent()) {
            throw new DomainException(CatalogErrorCode.DUPLICATE_SKU, "SKU " + sku + " is already in use");
        }
        AttributeRules rules = categories.rules(product.getCategoryId());
        ObjectNode options = options(rules, command.options(), productId, null);
        tenants.reserveSkus(1, () -> variants.countByStatus(VariantStatus.ACTIVE));
        ProductVariant variant = variants.saveAndFlush(new ProductVariant(productId, sku, options, command.trackingMode(),
                command.uom()));
        search.refreshProduct(productId);
        events.variant(variant, product, VariantChanged.Change.CREATED);
        return assembler.view(variant, rules);
    }

    /** Changes options, tracking mode (until stock has moved) and unit; the SKU stays. */
    @Transactional
    public VariantView update(UUID id, VariantCommand command) {
        ProductVariant variant = load(id);
        Versions.require(variant.getVersion(), command.version());
        if (!variant.getSku().equals(normalizeSku(command.sku()))) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A SKU cannot be changed; create a new variant");
        }
        Product product = products.load(variant.getProductId());
        product.requireOpen();
        AttributeRules rules = categories.rules(product.getCategoryId());
        variant.update(options(rules, command.options(), product.getId(), id), command.trackingMode(), command.uom());
        variants.saveAndFlush(variant);
        search.refreshProduct(product.getId());
        events.variant(variant, product, VariantChanged.Change.UPDATED);
        return assembler.view(variant, rules);
    }

    /** Takes the variant off sale (stock and history stay); frees a place under the SKU limit. */
    @Transactional
    public VariantView discontinue(UUID id) {
        ProductVariant variant = load(id);
        if (!variant.isActive()) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT_STATE, "The variant is already discontinued");
        }
        variant.discontinue();
        return changed(variant, VariantChanged.Change.DISCONTINUED);
    }

    /** Puts a discontinued variant back; counts against the SKU limit again. Not on a discontinued product. */
    @Transactional
    public VariantView reactivate(UUID id) {
        ProductVariant variant = load(id);
        if (variant.isActive()) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT_STATE, "The variant is already active");
        }
        products.load(variant.getProductId()).requireOpen();
        tenants.reserveSkus(1, () -> variants.countByStatus(VariantStatus.ACTIVE));
        variant.reactivate();
        return changed(variant, VariantChanged.Change.REACTIVATED);
    }

    /** Till and scanner search: exact SKU or barcode first, then SKU prefix and product words; at most 50. */
    @Transactional(readOnly = true)
    public List<VariantSummary> lookup(String text, boolean sellableOnly, int limit) {
        if (text.isBlank()) {
            return List.of();
        }
        List<UUID> ids = search.variants(text, sellableOnly, Math.clamp(limit, 1, MAX_LOOKUP));
        Map<UUID, ProductVariant> byId = byId(ids);
        return assembler.summaries(ids.stream().map(byId::get).toList());
    }

    /** Summaries of the given variants that exist. */
    @Transactional(readOnly = true)
    public Map<UUID, VariantSummary> summaries(Collection<UUID> ids) {
        Map<UUID, ProductVariant> byId = byId(ids);
        return assembler.summaries(List.copyOf(byId.values())).stream()
                .collect(Collectors.toMap(VariantSummary::variantId, Function.identity()));
    }

    /** 422 if any of the ids is not a variant of this tenant (e.g. a price for an unknown SKU). */
    @Transactional(readOnly = true)
    public void requireExisting(Collection<UUID> ids) {
        Set<UUID> wanted = new HashSet<>(ids);
        Set<UUID> found = variants.findByIdIn(wanted).stream().map(ProductVariant::getId).collect(Collectors.toSet());
        if (!found.containsAll(wanted)) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Unknown variant");
        }
    }

    /** True if the variant exists and belongs to the product. */
    @Transactional(readOnly = true)
    public boolean belongsTo(UUID variantId, UUID productId) {
        return variants.findById(variantId).map(variant -> variant.getProductId().equals(productId)).orElse(false);
    }

    /** The product's id, 404 if the variant does not exist. */
    @Transactional(readOnly = true)
    public UUID productOf(UUID variantId) {
        return load(variantId).getProductId();
    }

    private VariantView changed(ProductVariant variant, VariantChanged.Change change) {
        variants.saveAndFlush(variant);
        Product product = products.load(variant.getProductId());
        events.variant(variant, product, change);
        return assembler.view(variant, categories.rules(product.getCategoryId()));
    }

    private ObjectNode options(AttributeRules rules, Map<String, JsonNode> raw, UUID productId, @Nullable UUID self) {
        ObjectNode options = rules.normalize(raw, AttributeLevel.VARIANT);
        ProductService.requireCompleteOptions(rules, options);
        variants.findByProductIdAndOptionsKey(productId, ProductVariant.keyOf(options))
                .filter(other -> !other.getId().equals(self))
                .ifPresent(other -> {
                    throw new DomainException(CatalogErrorCode.DUPLICATE_VARIANT,
                            "Variant " + other.getSku() + " already has these options");
                });
        return options;
    }

    private Map<UUID, ProductVariant> byId(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return variants.findByIdIn(ids).stream().collect(Collectors.toMap(ProductVariant::getId, Function.identity(),
                (a, b) -> a, LinkedHashMap::new));
    }

    static String normalizeSku(String sku) {
        String normalized = sku.strip().toUpperCase(Locale.ROOT);
        if (!SKU.matcher(normalized).matches()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                    "A SKU has 1 to 40 letters, digits, '.', '_' or '-', starting with a letter or digit");
        }
        return normalized;
    }

    ProductVariant load(UUID id) {
        return variants.findById(id).orElseThrow(() -> new ResourceNotFoundException("Variant"));
    }
}
