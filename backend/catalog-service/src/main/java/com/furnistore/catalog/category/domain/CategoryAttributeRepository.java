package com.furnistore.catalog.category.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CategoryAttributeRepository extends JpaRepository<CategoryAttribute, UUID> {

    List<CategoryAttribute> findByCategoryIdIn(Collection<UUID> categoryIds);

    List<CategoryAttribute> findByCategoryId(UUID categoryId);
}
