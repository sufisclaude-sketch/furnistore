package com.furnistore.commons.storage;

import java.net.URI;
import java.time.Duration;

/**
 * The only way application code touches object storage (ADR-0009): S3 API semantics, implemented for
 * MinIO and Amazon S3 by {@link S3ObjectStorage}. Keys are chosen by the service (never a file name from
 * the client) and start with {@code tenants/<tenantId>/}. Failures surface as
 * {@code SERVICE_UNAVAILABLE} problems.
 */
public interface ObjectStoragePort {

    /** Stores (or replaces) the object. */
    void put(String key, byte[] content, String contentType);

    /** Deletes the object; deleting a missing object is not an error. */
    void delete(String key);

    /**
     * A time-limited URL that lets a browser or app read the object directly from storage, without our
     * credentials. Issue it only after the caller's access to the object has been checked.
     */
    URI presignedGet(String key, Duration validFor);
}
