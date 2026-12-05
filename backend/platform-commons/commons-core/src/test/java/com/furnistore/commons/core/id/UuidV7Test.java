package com.furnistore.commons.core.id;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UuidV7Test {

    @Test
    void shouldCarryVersionVariantAndTimestamp() {
        long now = System.currentTimeMillis();
        UUID id = UuidV7.at(now);
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(UuidV7.timestampOf(id)).isEqualTo(Instant.ofEpochMilli(now));
    }

    @Test
    void shouldBeUniqueAndTimeOrdered() {
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            ids.add(UuidV7.next());
        }
        assertThat(ids).hasSize(10_000);
        assertThat(UuidV7.at(1_000).compareTo(UuidV7.at(2_000))).isNegative();
    }

    @Test
    void shouldRejectOtherVersions() {
        assertThatThrownBy(() -> UuidV7.timestampOf(UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
    }
}
