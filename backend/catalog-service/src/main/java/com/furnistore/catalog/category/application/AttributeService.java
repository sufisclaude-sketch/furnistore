package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AllowedValue;
import com.furnistore.catalog.category.domain.AttributeDataType;
import com.furnistore.catalog.category.domain.AttributeDefinition;
import com.furnistore.catalog.category.domain.AttributeDefinitionRepository;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.shared.application.Versions;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Attribute definitions: what can be said about products (material, dimensions) and their variants (fabric, colour). */
@Service
public class AttributeService {

    public record AttributeCommand(String code, String nameEn, @Nullable String nameAr, AttributeDataType dataType,
                                   AttributeLevel level, @Nullable String unit, List<AllowedValue> allowedValues,
                                   @Nullable Long version) {
    }

    /** Published in-process after an attribute's names or choice labels may have changed (products re-index their search text). */
    public record AttributeRelabelled(String code) {
    }

    private final AttributeDefinitionRepository definitions;
    private final ApplicationEventPublisher events;

    public AttributeService(AttributeDefinitionRepository definitions, ApplicationEventPublisher events) {
        this.definitions = definitions;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<AttributeView> list(@Nullable AttributeLevel level) {
        return (level == null ? definitions.findAllByOrderByCodeAsc() : definitions.findByLevelOrderByCodeAsc(level))
                .stream().map(AttributeView::of).toList();
    }

    @Transactional(readOnly = true)
    public AttributeView get(UUID id) {
        return AttributeView.of(load(id));
    }

    @Transactional
    public AttributeView create(AttributeCommand command) {
        if (definitions.findByCode(command.code()).isPresent()) {
            throw new DomainException(CatalogErrorCode.DUPLICATE_CODE, "An attribute with code " + command.code() + " exists");
        }
        return AttributeView.of(definitions.saveAndFlush(new AttributeDefinition(command.code(), command.nameEn(),
                command.nameAr(), command.dataType(), command.level(), command.unit(), command.allowedValues())));
    }

    @Transactional
    public AttributeView update(UUID id, AttributeCommand command) {
        AttributeDefinition definition = load(id);
        Versions.require(definition.getVersion(), command.version());
        if (!definition.getCode().equals(command.code()) || definition.getDataType() != command.dataType()
                || definition.getLevel() != command.level()) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                    "An attribute's code, data type and level cannot be changed");
        }
        definition.update(command.nameEn(), command.nameAr(), command.unit(), command.allowedValues());
        AttributeView view = AttributeView.of(definitions.saveAndFlush(definition));
        events.publishEvent(new AttributeRelabelled(definition.getCode()));
        return view;
    }

    @Transactional
    public AttributeView deactivate(UUID id) {
        AttributeDefinition definition = load(id);
        definition.deactivate();
        return AttributeView.of(definitions.saveAndFlush(definition));
    }

    @Transactional
    public AttributeView reactivate(UUID id) {
        AttributeDefinition definition = load(id);
        definition.reactivate();
        return AttributeView.of(definitions.saveAndFlush(definition));
    }

    /**
     * A search filter from a query parameter {@code attr.<code>=<value>}: the value read as the
     * attribute's type (number, true/false, choice code or text). Unknown attributes and DIMENSIONS
     * (not filterable) are 422 {@code INVALID_ATTRIBUTE}.
     */
    @Transactional(readOnly = true)
    public AttributeFilter filter(String code, String raw) {
        AttributeDefinition definition = definitions.findByCode(code)
                .orElseThrow(() -> new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE, "Unknown attribute " + code));
        JsonNodeFactory nodes = JsonNodeFactory.instance;
        String text = raw.strip();
        JsonNode value = switch (definition.getDataType()) {
            case NUMBER -> {
                try {
                    yield nodes.numberNode(new BigDecimal(text));
                } catch (NumberFormatException e) {
                    throw new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE, "Attribute " + code + " must be a number");
                }
            }
            case BOOLEAN -> {
                if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
                    throw new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE, "Attribute " + code + " must be true or false");
                }
                yield nodes.booleanNode(Boolean.parseBoolean(text.toLowerCase(Locale.ROOT)));
            }
            case DIMENSIONS -> throw new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE,
                    "Attribute " + code + " (dimensions) cannot be used as a filter");
            case ENUM, TEXT -> nodes.stringNode(text);
        };
        return new AttributeFilter(code, definition.getLevel(), definition.normalize(value));
    }

    private AttributeDefinition load(UUID id) {
        return definitions.findById(id).orElseThrow(() -> new ResourceNotFoundException("Attribute"));
    }
}
