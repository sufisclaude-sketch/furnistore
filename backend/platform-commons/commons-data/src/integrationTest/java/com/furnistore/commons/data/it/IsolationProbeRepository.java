package com.furnistore.commons.data.it;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface IsolationProbeRepository extends JpaRepository<IsolationProbe, UUID> {
}
