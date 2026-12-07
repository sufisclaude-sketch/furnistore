package com.furnistore.catalog.media.application;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** An image with a short-lived signed URL ({@code urlExpiresAt}); fetch the list again for fresh URLs. */
public record ImageView(UUID id, UUID productId, @Nullable UUID variantId, String contentType, long sizeBytes,
                        int sortOrder, boolean primary, @Nullable String altEn, @Nullable String altAr, URI url,
                        Instant urlExpiresAt, long version) {
}
