package com.furnistore.catalog.category.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttributeDefinitionRepository extends JpaRepository<AttributeDefinition, UUID> {

    Optional<AttributeDefinition> findByCode(String code);

    List<AttributeDefinition> findAllByOrderByCodeAsc();

    List<AttributeDefinition> findByLevelOrderByCodeAsc(AttributeLevel level);

    List<AttributeDefinition> findByIdIn(Collection<UUID> ids);
}
