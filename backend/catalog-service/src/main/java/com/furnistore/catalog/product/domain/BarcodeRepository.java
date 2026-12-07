package com.furnistore.catalog.product.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BarcodeRepository extends JpaRepository<Barcode, UUID> {

    Optional<Barcode> findByValue(String value);

    List<Barcode> findByVariantIdOrderByPrimaryDescValueAsc(UUID variantId);

    List<Barcode> findByVariantIdIn(Collection<UUID> variantIds);
}
