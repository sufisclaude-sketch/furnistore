package com.furnistore.catalog.media.application;

import com.furnistore.catalog.media.domain.ProductImage;
import com.furnistore.catalog.media.domain.ProductImageRepository;
import com.furnistore.catalog.product.application.ProductService;
import com.furnistore.catalog.product.application.VariantService;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.commons.storage.ObjectStoragePort;
import com.furnistore.commons.storage.StorageProperties;
import com.furnistore.commons.storage.upload.FileType;
import com.furnistore.commons.storage.upload.UploadInspector;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Product images in object storage (S3 API; MinIO locally). Uploads are checked by content (JPEG,
 * PNG or WebP by their magic bytes, size limit, malware-scan hook), stored under a key the service
 * builds, and handed out only as short-lived presigned URLs: the bucket is never public.
 */
@Service
public class ImageService {

    public record ImageUpload(byte[] content, @Nullable UUID variantId, @Nullable String altEn, @Nullable String altAr) {
    }

    public record ImageUpdate(@Nullable UUID variantId, int sortOrder, boolean primary, @Nullable String altEn,
                              @Nullable String altAr, @Nullable Long version) {
    }

    public static final int MAX_PER_PRODUCT = 10;
    private static final Set<FileType> ACCEPTED = Set.of(FileType.JPEG, FileType.PNG, FileType.WEBP);
    private static final Logger log = LoggerFactory.getLogger(ImageService.class);

    private final ProductImageRepository images;
    private final ProductService products;
    private final VariantService variants;
    private final ObjectStoragePort storage;
    private final UploadInspector inspector;
    private final Duration urlLifetime;

    ImageService(ProductImageRepository images, ProductService products, VariantService variants,
                 ObjectStoragePort storage, UploadInspector inspector, StorageProperties properties) {
        this.images = images;
        this.products = products;
        this.variants = variants;
        this.storage = storage;
        this.inspector = inspector;
        this.urlLifetime = properties.presignedUrlLifetime();
    }

    @Transactional(readOnly = true)
    public List<ImageView> list(UUID productId) {
        products.get(productId);
        return images.findByProductIdOrderBySortOrderAscCreatedAtAsc(productId).stream().map(this::view).toList();
    }

    /** The primary image of each of the given products that has one. */
    @Transactional(readOnly = true)
    public Map<UUID, ImageView> primaryImages(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return images.findByProductIdInAndPrimaryTrue(productIds).stream().map(this::view)
                .collect(Collectors.toMap(ImageView::productId, Function.identity(), (a, b) -> a));
    }

    /**
     * Stores an image (at most {@value #MAX_PER_PRODUCT} per product; the first becomes primary). The
     * object is written first; if the transaction then fails, it is deleted again.
     */
    @Transactional
    public ImageView upload(UUID productId, ImageUpload upload) {
        products.get(productId);
        requireVariantOf(upload.variantId(), productId);
        long count = images.countByProductId(productId);
        if (count >= MAX_PER_PRODUCT) {
            throw new DomainException(CatalogErrorCode.IMAGE_LIMIT_REACHED,
                    "A product has at most " + MAX_PER_PRODUCT + " images; delete one first");
        }
        UploadInspector.InspectedUpload inspected = inspector.inspect(upload.content(), ACCEPTED);
        String key = "tenants/" + TenantContext.require().tenantId() + "/products/" + productId + "/images/"
                + UuidV7.next() + "." + inspected.type().extension();
        storage.put(key, inspected.content(), inspected.type().mediaType());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    deleteQuietly(key);
                }
            }
        });
        ProductImage image = images.saveAndFlush(new ProductImage(productId, upload.variantId(), key,
                inspected.type().mediaType(), inspected.content().length, (int) count, count == 0, upload.altEn(),
                upload.altAr()));
        return view(image);
    }

    /** Changes order, alt texts, the variant shown, or makes the image primary. */
    @Transactional
    public ImageView update(UUID productId, UUID imageId, ImageUpdate update) {
        ProductImage image = load(productId, imageId);
        Versions.require(image.getVersion(), update.version());
        requireVariantOf(update.variantId(), productId);
        image.describe(update.variantId(), update.sortOrder(), update.altEn(), update.altAr());
        if (update.primary() && !image.isPrimary()) {
            images.findByProductIdOrderBySortOrderAscCreatedAtAsc(productId).stream().filter(ProductImage::isPrimary)
                    .forEach(other -> {
                        other.makePrimary(false);
                        images.saveAndFlush(other);
                    });
            image.makePrimary(true);
        } else if (!update.primary() && image.isPrimary()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "Make another image primary instead");
        }
        return view(images.saveAndFlush(image));
    }

    /** Deletes the image; the stored object is removed after commit. The next image becomes primary. */
    @Transactional
    public void delete(UUID productId, UUID imageId) {
        ProductImage image = load(productId, imageId);
        images.delete(image);
        images.flush();
        if (image.isPrimary()) {
            images.findByProductIdOrderBySortOrderAscCreatedAtAsc(productId).stream().findFirst().ifPresent(next -> {
                next.makePrimary(true);
                images.saveAndFlush(next);
            });
        }
        String key = image.getObjectKey();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(key);
            }
        });
    }

    private void requireVariantOf(@Nullable UUID variantId, UUID productId) {
        if (variantId != null && !variants.belongsTo(variantId, productId)) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The variant is not one of this product's");
        }
    }

    private ProductImage load(UUID productId, UUID imageId) {
        return images.findById(imageId).filter(image -> image.getProductId().equals(productId))
                .orElseThrow(() -> new ResourceNotFoundException("Image"));
    }

    private ImageView view(ProductImage image) {
        return new ImageView(image.getId(), image.getProductId(), image.getVariantId(), image.getContentType(),
                image.getSizeBytes(), image.getSortOrder(), image.isPrimary(), image.getAltEn(), image.getAltAr(),
                storage.presignedGet(image.getObjectKey(), urlLifetime), Instant.now().plus(urlLifetime),
                image.getVersion());
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            // An orphaned object costs only storage; a lifecycle rule or a later sweep removes it.
            log.warn("Could not delete stored image object; it is now orphaned", e);
        }
    }
}
