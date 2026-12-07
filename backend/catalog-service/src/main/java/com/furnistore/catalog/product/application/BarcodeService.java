package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.CategoryService;
import com.furnistore.catalog.product.api.event.VariantChanged;
import com.furnistore.catalog.product.domain.Barcode;
import com.furnistore.catalog.product.domain.BarcodeRepository;
import com.furnistore.catalog.product.domain.BarcodeSequence;
import com.furnistore.catalog.product.domain.BarcodeSequenceRepository;
import com.furnistore.catalog.product.domain.BarcodeType;
import com.furnistore.catalog.product.domain.Gtin;
import com.furnistore.catalog.product.domain.Product;
import com.furnistore.catalog.product.domain.ProductVariant;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.tenancy.application.CatalogTenantCreated;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Barcodes of variants: a manufacturer's EAN-13 / UPC-A / Code 128, or an internal EAN-13 the store
 * prints itself (in-store range {@code 20…}, from a per-tenant counter). Unique in the tenant, so a
 * scan finds exactly one variant. The first barcode of a variant is its primary one.
 */
@Service
public class BarcodeService {

    public record BarcodeCommand(@Nullable String value, BarcodeType type) {
    }

    public static final int MAX_PER_VARIANT = 10;

    private final BarcodeRepository barcodes;
    private final BarcodeSequenceRepository sequences;
    private final VariantService variants;
    private final ProductService products;
    private final CategoryService categories;
    private final ProductSearch search;
    private final ProductEvents events;
    private final VariantAssembler assembler;

    BarcodeService(BarcodeRepository barcodes, BarcodeSequenceRepository sequences, VariantService variants,
                   ProductService products, CategoryService categories, ProductSearch search, ProductEvents events,
                   VariantAssembler assembler) {
        this.barcodes = barcodes;
        this.sequences = sequences;
        this.variants = variants;
        this.products = products;
        this.categories = categories;
        this.search = search;
        this.events = events;
        this.assembler = assembler;
    }

    /**
     * Adds a barcode. With type {@code INTERNAL} and no value, the next internal number is generated
     * (under a lock on the tenant's counter, so two requests never get the same one).
     */
    @Transactional
    public VariantView add(UUID variantId, BarcodeCommand command) {
        ProductVariant variant = variants.load(variantId);
        List<Barcode> own = barcodes.findByVariantIdOrderByPrimaryDescValueAsc(variantId);
        if (own.size() >= MAX_PER_VARIANT) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "A variant has at most " + MAX_PER_VARIANT + " barcodes");
        }
        String value;
        if (command.value() == null || command.value().isBlank()) {
            if (command.type() != BarcodeType.INTERNAL) {
                throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Only INTERNAL barcodes can be generated");
            }
            value = nextInternal();
        } else {
            value = command.value().strip();
            Barcode.validate(value, command.type());
            if (barcodes.findByValue(value).isPresent()) {
                throw new DomainException(CatalogErrorCode.DUPLICATE_BARCODE, "Barcode " + value + " is already in use");
            }
        }
        barcodes.saveAndFlush(new Barcode(variantId, value, command.type(), own.isEmpty()));
        return changed(variant);
    }

    /** Removes a barcode; if it was the primary one, the next one becomes primary. */
    @Transactional
    public VariantView remove(UUID variantId, UUID barcodeId) {
        ProductVariant variant = variants.load(variantId);
        Barcode barcode = barcodes.findById(barcodeId).filter(found -> found.getVariantId().equals(variantId))
                .orElseThrow(() -> new ResourceNotFoundException("Barcode"));
        barcodes.delete(barcode);
        barcodes.flush();
        if (barcode.isPrimary()) {
            barcodes.findByVariantIdOrderByPrimaryDescValueAsc(variantId).stream().findFirst().ifPresent(next -> {
                next.makePrimary(true);
                barcodes.saveAndFlush(next);
            });
        }
        return changed(variant);
    }

    /** The variant a scanned barcode belongs to (404 if unknown). */
    @Transactional(readOnly = true)
    public VariantView lookup(String value) {
        Barcode barcode = barcodes.findByValue(value.strip()).orElseThrow(() -> new ResourceNotFoundException("Barcode"));
        return variants.get(barcode.getVariantId());
    }

    /** Every new tenant gets its internal barcode counter, in the transaction that creates its catalog. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(CatalogTenantCreated event) {
        sequences.saveAndFlush(new BarcodeSequence(1));
    }

    private String nextInternal() {
        BarcodeSequence sequence = sequences.findCurrentForUpdate()
                .orElseGet(() -> sequences.saveAndFlush(new BarcodeSequence(1)));
        String value;
        do {
            // Skips numbers someone already entered by hand as INTERNAL values.
            value = Gtin.internalEan13(sequence.take());
        } while (barcodes.findByValue(value).isPresent());
        sequences.saveAndFlush(sequence);
        return value;
    }

    private VariantView changed(ProductVariant variant) {
        Product product = products.load(variant.getProductId());
        search.refreshProduct(product.getId());
        events.variant(variant, product, VariantChanged.Change.UPDATED);
        return assembler.view(variant, categories.rules(product.getCategoryId()));
    }
}
