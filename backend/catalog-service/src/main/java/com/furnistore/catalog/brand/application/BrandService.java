package com.furnistore.catalog.brand.application;

import com.furnistore.catalog.brand.domain.Brand;
import com.furnistore.catalog.brand.domain.BrandRepository;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BrandService {

    public record BrandCommand(String code, String nameEn, @Nullable String nameAr, @Nullable Long version) {
    }

    /** Published in-process after a brand's names changed (products re-index their search text). */
    public record BrandRenamed(UUID brandId) {
    }

    private final BrandRepository brands;
    private final ApplicationEventPublisher events;

    public BrandService(BrandRepository brands, ApplicationEventPublisher events) {
        this.brands = brands;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<BrandView> list() {
        return brands.findAllByOrderByNameEnAsc().stream().map(BrandView::of).toList();
    }

    @Transactional(readOnly = true)
    public BrandView get(UUID id) {
        return BrandView.of(load(id));
    }

    /** The brand, which must be active (new products can only use active brands). */
    @Transactional(readOnly = true)
    public BrandView requireActive(UUID id) {
        Brand brand = load(id);
        if (!brand.isActive()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The brand is inactive");
        }
        return BrandView.of(brand);
    }

    @Transactional(readOnly = true)
    public Map<UUID, BrandView> views(Set<UUID> ids) {
        return brands.findByIdIn(ids).stream().map(BrandView::of)
                .collect(Collectors.toMap(BrandView::id, Function.identity()));
    }

    @Transactional
    public BrandView create(BrandCommand command) {
        if (brands.findByCode(command.code()).isPresent()) {
            throw new DomainException(CatalogErrorCode.DUPLICATE_CODE, "A brand with code " + command.code() + " exists");
        }
        return BrandView.of(brands.saveAndFlush(new Brand(command.code(), command.nameEn(), command.nameAr())));
    }

    @Transactional
    public BrandView update(UUID id, BrandCommand command) {
        Brand brand = load(id);
        Versions.require(brand.getVersion(), command.version());
        if (!brand.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A brand code cannot be changed");
        }
        boolean renamed = !brand.getNameEn().equals(command.nameEn()) || !Objects.equals(brand.getNameAr(), command.nameAr());
        brand.rename(command.nameEn(), command.nameAr());
        brands.saveAndFlush(brand);
        if (renamed) {
            events.publishEvent(new BrandRenamed(id));
        }
        return BrandView.of(brand);
    }

    @Transactional
    public BrandView deactivate(UUID id) {
        Brand brand = load(id);
        brand.deactivate();
        return BrandView.of(brands.saveAndFlush(brand));
    }

    @Transactional
    public BrandView reactivate(UUID id) {
        Brand brand = load(id);
        brand.reactivate();
        return BrandView.of(brands.saveAndFlush(brand));
    }

    private Brand load(UUID id) {
        return brands.findById(id).orElseThrow(() -> new ResourceNotFoundException("Brand"));
    }
}
