package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AttributeDefinition;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.DomainException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The attributes of one category (its own and inherited ones), used to check a product's attributes
 * and its variants' options: only attributes the category asks for, at the right level, with valid
 * values; required ones present before a product goes on sale.
 */
public final class AttributeRules {

    private final Map<String, AttributeDefinition> byCode;
    private final Set<String> required;

    AttributeRules(Map<String, AttributeDefinition> byCode, Set<String> required) {
        this.byCode = Map.copyOf(byCode);
        this.required = Set.copyOf(required);
    }

    /**
     * Checks and normalises {@code values} for {@code level}: unknown, inactive or wrong-level
     * attributes and invalid values are 422 {@code INVALID_ATTRIBUTE}; JSON nulls are dropped. Keys
     * come out sorted, so equal options always serialise the same way.
     */
    public ObjectNode normalize(Map<String, JsonNode> values, AttributeLevel level) {
        Map<String, JsonNode> sorted = new TreeMap<>();
        values.forEach((code, value) -> {
            if (value == null || value.isNull()) {
                return;
            }
            AttributeDefinition definition = byCode.get(code);
            if (definition == null || !definition.isActive() || definition.getLevel() != level) {
                throw new DomainException(CatalogErrorCode.INVALID_ATTRIBUTE, "Attribute " + code + " does not apply to "
                        + (level == AttributeLevel.PRODUCT ? "products" : "variant options") + " in this category");
            }
            sorted.put(code, definition.normalize(value));
        });
        ObjectNode result = Json.object();
        sorted.forEach(result::set);
        return result;
    }

    /** Re-checks stored values, e.g. after the product moved to another category. */
    public ObjectNode normalize(JsonNode stored, AttributeLevel level) {
        Map<String, JsonNode> values = new TreeMap<>();
        stored.properties().forEach(entry -> values.put(entry.getKey(), entry.getValue()));
        return normalize(values, level);
    }

    /** Codes of required attributes of {@code level} missing in {@code stored}, sorted. */
    public List<String> missingRequired(JsonNode stored, AttributeLevel level) {
        return required.stream()
                .filter(code -> byCode.get(code).getLevel() == level && byCode.get(code).isActive())
                .filter(code -> !stored.has(code) || stored.get(code).isNull())
                .sorted()
                .toList();
    }

    /** Variant options as people read them, e.g. "Grey velvet, 3-seater", in the order of the codes. */
    public String describe(JsonNode options, boolean arabic) {
        List<String> parts = new ArrayList<>();
        new TreeMap<>(options.properties().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)))
                .forEach((code, value) -> {
                    AttributeDefinition definition = byCode.get(code);
                    parts.add(definition == null ? value.asString() : definition.label(value, arabic));
                });
        return String.join(", ", parts);
    }
}
