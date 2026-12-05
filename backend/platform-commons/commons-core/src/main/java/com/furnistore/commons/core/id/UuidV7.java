package com.furnistore.commons.core.id;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * Application-generated UUIDv7 (RFC 9562): 48-bit Unix milliseconds, version 7, 74 random bits.
 * Time-ordered, so new rows land at the end of B-tree indexes; never sequential or guessable.
 * Entities use Hibernate's {@code @UuidGenerator(style = VERSION_7)}; this class is for ids needed
 * before an entity exists (event ids, platform rows whose id is known up front).
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {
    }

    public static UUID next() {
        return at(System.currentTimeMillis());
    }

    static UUID at(long epochMillis) {
        long randA = RANDOM.nextInt() & 0x0FFFL;
        long msb = (epochMillis << 16) | (0x7L << 12) | randA;
        long lsb = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }

    /** The creation time encoded in a UUIDv7. */
    public static Instant timestampOf(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("Not a UUIDv7");
        }
        return Instant.ofEpochMilli(uuid.getMostSignificantBits() >>> 16);
    }
}
