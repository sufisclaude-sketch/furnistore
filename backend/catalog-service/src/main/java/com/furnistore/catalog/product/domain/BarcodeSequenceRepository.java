package com.furnistore.catalog.product.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface BarcodeSequenceRepository extends JpaRepository<BarcodeSequence, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from BarcodeSequence s")
    Optional<BarcodeSequence> findCurrentForUpdate();
}
