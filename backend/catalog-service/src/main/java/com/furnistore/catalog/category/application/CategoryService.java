package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AttributeDefinition;
import com.furnistore.catalog.category.domain.AttributeDefinitionRepository;
import com.furnistore.catalog.category.domain.Category;
import com.furnistore.catalog.category.domain.CategoryAttribute;
import com.furnistore.catalog.category.domain.CategoryAttributeRepository;
import com.furnistore.catalog.category.domain.CategoryRepository;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The category tree and the attributes each category asks for. */
@Service
public class CategoryService {

    public record CategoryCommand(@Nullable UUID parentId, String code, String nameEn, @Nullable String nameAr,
                                  int sortOrder, @Nullable Long version) {
    }

    public record CategoryAttributeCommand(UUID attributeId, boolean required, int sortOrder) {
    }

    /** Published in-process after a category's names changed (products re-index their search text). */
    public record CategoryRenamed(UUID categoryId) {
    }

    private final CategoryRepository categories;
    private final CategoryAttributeRepository categoryAttributes;
    private final AttributeDefinitionRepository definitions;
    private final ApplicationEventPublisher events;

    public CategoryService(CategoryRepository categories, CategoryAttributeRepository categoryAttributes,
                           AttributeDefinitionRepository definitions, ApplicationEventPublisher events) {
        this.categories = categories;
        this.categoryAttributes = categoryAttributes;
        this.definitions = definitions;
        this.events = events;
    }

    /** The whole tree, siblings by sort order and name. */
    @Transactional(readOnly = true)
    public List<CategoryNode> tree() {
        List<Category> all = categories.findAllByOrderByDepthAscSortOrderAscNameEnAsc();
        Map<UUID, List<Category>> byParent = new HashMap<>();
        all.forEach(category -> byParent.computeIfAbsent(category.getParentId(), key -> new ArrayList<>()).add(category));
        return children(null, byParent);
    }

    private static List<CategoryNode> children(@Nullable UUID parentId, Map<UUID, List<Category>> byParent) {
        return byParent.getOrDefault(parentId, List.of()).stream()
                .map(category -> new CategoryNode(CategoryView.of(category), children(category.getId(), byParent)))
                .toList();
    }

    @Transactional(readOnly = true)
    public CategoryView get(UUID id) {
        return CategoryView.of(load(id));
    }

    /** The category, which must be active (a product can only be placed in an active category). */
    @Transactional(readOnly = true)
    public CategoryView requireActive(UUID id) {
        Category category = load(id);
        if (!category.isActive()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The category is inactive");
        }
        return CategoryView.of(category);
    }

    /** {@code /<root>/.../<id>/}: every category in the subtree has a path starting with it. */
    @Transactional(readOnly = true)
    public String pathOf(UUID id) {
        return load(id).getPath();
    }

    @Transactional
    public CategoryView create(CategoryCommand command) {
        if (categories.findByCode(command.code()).isPresent()) {
            throw duplicate(command.code());
        }
        Category parent = command.parentId() == null ? null : loadActive(command.parentId());
        if (parent != null && parent.getDepth() >= Category.MAX_DEPTH) {
            throw Category.tooDeep();
        }
        Category category = categories.saveAndFlush(new Category(command.code(), command.nameEn(), command.nameAr(),
                command.sortOrder()));
        category.placeUnder(parent);
        return CategoryView.of(categories.saveAndFlush(category));
    }

    @Transactional
    public CategoryView update(UUID id, CategoryCommand command) {
        Category category = load(id);
        Versions.require(category.getVersion(), command.version());
        if (!category.getCode().equals(command.code())) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "A category code cannot be changed");
        }
        boolean renamed = !category.getNameEn().equals(command.nameEn())
                || !java.util.Objects.equals(category.getNameAr(), command.nameAr());
        category.update(command.nameEn(), command.nameAr(), command.sortOrder());
        categories.saveAndFlush(category);
        if (renamed) {
            events.publishEvent(new CategoryRenamed(id));
        }
        return CategoryView.of(category);
    }

    /** Moves a category, with its subtree, under another parent ({@code null} = to the top level). */
    @Transactional
    public CategoryView move(UUID id, @Nullable UUID newParentId, @Nullable Long version) {
        Category category = load(id);
        Versions.require(category.getVersion(), version);
        Category parent = newParentId == null ? null : loadActive(newParentId);
        if (parent != null && parent.isWithin(category)) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION,
                    "A category cannot be moved under itself or one of its subcategories");
        }
        String oldPrefix = category.getPath();
        int newDepth = parent == null ? 1 : parent.getDepth() + 1;
        int depthShift = newDepth - category.getDepth();
        if (categories.maxDepthWithin(oldPrefix) + depthShift > Category.MAX_DEPTH) {
            throw Category.tooDeep();
        }
        String newPrefix = (parent == null ? "/" : parent.getPath()) + id + "/";
        categories.moveDescendants(oldPrefix, newPrefix, depthShift);
        Category reloaded = load(id);
        reloaded.placeUnder(newParentId == null ? null : load(newParentId));
        return CategoryView.of(categories.saveAndFlush(reloaded));
    }

    @Transactional
    public CategoryView deactivate(UUID id) {
        Category category = load(id);
        category.deactivate();
        return CategoryView.of(categories.saveAndFlush(category));
    }

    @Transactional
    public CategoryView reactivate(UUID id) {
        Category category = load(id);
        if (category.getParentId() != null && !load(category.getParentId()).isActive()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Reactivate the parent category first");
        }
        category.reactivate();
        return CategoryView.of(categories.saveAndFlush(category));
    }

    /** Replaces the attributes set directly on the category (inherited ones are not affected). */
    @Transactional
    public List<EffectiveAttribute> setAttributes(UUID id, List<CategoryAttributeCommand> commands) {
        load(id);
        Set<UUID> attributeIds = commands.stream().map(CategoryAttributeCommand::attributeId).collect(Collectors.toSet());
        if (attributeIds.size() != commands.size()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "An attribute is listed twice");
        }
        if (definitions.findByIdIn(attributeIds).size() != attributeIds.size()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "Unknown attribute");
        }
        categoryAttributes.deleteAllInBatch(categoryAttributes.findByCategoryId(id));
        categoryAttributes.flush();
        categoryAttributes.saveAllAndFlush(commands.stream()
                .map(command -> new CategoryAttribute(id, command.attributeId(), command.required(), command.sortOrder()))
                .toList());
        return attributes(id);
    }

    /** The category's attributes with inherited ones, by sort order then code. */
    @Transactional(readOnly = true)
    public List<EffectiveAttribute> attributes(UUID id) {
        Category category = load(id);
        List<UUID> lineage = category.lineage();
        Map<UUID, CategoryAttribute> nearest = new LinkedHashMap<>();
        Map<UUID, Integer> level = new HashMap<>();
        for (int i = 0; i < lineage.size(); i++) {
            level.put(lineage.get(i), i);
        }
        categoryAttributes.findByCategoryIdIn(lineage).stream()
                .sorted(Comparator.comparing(link -> level.get(link.getCategoryId())))
                .forEach(link -> nearest.put(link.getAttributeId(), link));
        Map<UUID, AttributeDefinition> byId = definitions.findByIdIn(nearest.keySet()).stream()
                .collect(Collectors.toMap(AttributeDefinition::getId, Function.identity()));
        return nearest.values().stream()
                .map(link -> new EffectiveAttribute(AttributeView.of(byId.get(link.getAttributeId())), link.isRequired(),
                        link.getSortOrder(), link.getCategoryId()))
                .sorted(Comparator.comparingInt(EffectiveAttribute::sortOrder)
                        .thenComparing(attribute -> attribute.attribute().code()))
                .toList();
    }

    /** Rules for products placed in this category. */
    @Transactional(readOnly = true)
    public AttributeRules rules(UUID categoryId) {
        List<EffectiveAttribute> effective = attributes(categoryId);
        Map<UUID, AttributeDefinition> byId = definitions.findByIdIn(
                        effective.stream().map(attribute -> attribute.attribute().id()).toList()).stream()
                .collect(Collectors.toMap(AttributeDefinition::getId, Function.identity()));
        Map<String, AttributeDefinition> byCode = new HashMap<>();
        Set<String> required = new HashSet<>();
        for (EffectiveAttribute attribute : effective) {
            byCode.put(attribute.attribute().code(), byId.get(attribute.attribute().id()));
            if (attribute.required()) {
                required.add(attribute.attribute().code());
            }
        }
        return new AttributeRules(byCode, required);
    }

    /** Names of the given categories (for search text and events). */
    @Transactional(readOnly = true)
    public Map<UUID, CategoryView> views(Set<UUID> ids) {
        return categories.findByIdIn(ids).stream().map(CategoryView::of)
                .collect(Collectors.toMap(CategoryView::id, Function.identity()));
    }

    private Category load(UUID id) {
        return categories.findById(id).orElseThrow(() -> new ResourceNotFoundException("Category"));
    }

    private Category loadActive(UUID id) {
        Category category = load(id);
        if (!category.isActive()) {
            throw new DomainException(CommonErrorCode.BUSINESS_RULE_VIOLATION, "The parent category is inactive");
        }
        return category;
    }

    private static DomainException duplicate(String code) {
        return new DomainException(CatalogErrorCode.DUPLICATE_CODE, "A category with code " + code + " exists");
    }
}
