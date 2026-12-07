package com.furnistore.catalog.category.application;

import com.furnistore.catalog.category.domain.AllowedValue;
import com.furnistore.catalog.category.domain.AttributeDataType;
import com.furnistore.catalog.category.domain.AttributeDefinition;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttributeRulesTest {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final AttributeDefinition material = new AttributeDefinition("material", "Material", "الخامة",
            AttributeDataType.ENUM, AttributeLevel.PRODUCT, null,
            List.of(new AllowedValue("TEAK", "Teak", "ساج"), new AllowedValue("OAK", "Oak", "بلوط")));
    private final AttributeDefinition dimensions = new AttributeDefinition("dimensions", "Dimensions", null,
            AttributeDataType.DIMENSIONS, AttributeLevel.PRODUCT, "cm", List.of());
    private final AttributeDefinition seats = new AttributeDefinition("seats", "Seats", null,
            AttributeDataType.NUMBER, AttributeLevel.PRODUCT, null, List.of());
    private final AttributeDefinition foldable = new AttributeDefinition("foldable", "Foldable", null,
            AttributeDataType.BOOLEAN, AttributeLevel.PRODUCT, null, List.of());
    private final AttributeDefinition care = new AttributeDefinition("care", "Care", null,
            AttributeDataType.TEXT, AttributeLevel.PRODUCT, null, List.of());
    private final AttributeDefinition colour = new AttributeDefinition("colour", "Colour", "اللون",
            AttributeDataType.ENUM, AttributeLevel.VARIANT, null,
            List.of(new AllowedValue("GREY", "Grey", "رمادي"), new AllowedValue("BEIGE", "Beige", null)));

    private final AttributeRules rules = new AttributeRules(
            Map.of("material", material, "dimensions", dimensions, "seats", seats, "foldable", foldable, "care", care,
                    "colour", colour),
            Set.of("material", "colour"));

    @Test
    void shouldNormalizeValuesAndSortKeys() {
        Map<String, JsonNode> values = new LinkedHashMap<>();
        values.put("seats", NODES.numberNode(3.0));
        values.put("material", NODES.stringNode(" teak "));
        values.put("foldable", NODES.booleanNode(false));
        values.put("care", NODES.stringNode("  Wipe with a dry cloth "));
        values.put("dimensions", Json.object().put("length", 220).put("width", 90.0).put("height", 85));
        values.put("ignored", NODES.nullNode());

        JsonNode normalized = rules.normalize(values, AttributeLevel.PRODUCT);

        assertThat(Json.write(normalized)).isEqualTo("{\"care\":\"Wipe with a dry cloth\",\"dimensions\":"
                + "{\"length\":220,\"width\":90,\"height\":85},\"foldable\":false,\"material\":\"TEAK\",\"seats\":3}");
    }

    @Test
    void shouldRejectUnknownWrongLevelAndInvalidValues() {
        assertInvalid(Map.of("legs", NODES.numberNode(4)), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("colour", NODES.stringNode("GREY")), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("material", NODES.stringNode("PLASTIC")), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("seats", NODES.stringNode("three")), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("foldable", NODES.stringNode("yes")), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("care", NODES.stringNode("x".repeat(201))), AttributeLevel.PRODUCT);
        assertInvalid(Map.of("dimensions", Json.object().put("length", 220).put("width", 0).put("height", 85)),
                AttributeLevel.PRODUCT);
        assertInvalid(Map.of("dimensions", Json.object().put("length", 220)), AttributeLevel.PRODUCT);
    }

    @Test
    void shouldRejectInactiveAttributes() {
        material.deactivate();
        assertInvalid(Map.of("material", NODES.stringNode("TEAK")), AttributeLevel.PRODUCT);
        assertThat(rules.missingRequired(Json.object(), AttributeLevel.PRODUCT)).isEmpty();
    }

    @Test
    void shouldListMissingRequiredPerLevel() {
        assertThat(rules.missingRequired(Json.object().put("seats", 3), AttributeLevel.PRODUCT)).containsExactly("material");
        assertThat(rules.missingRequired(Json.object(), AttributeLevel.VARIANT)).containsExactly("colour");
        assertThat(rules.missingRequired(Json.object().put("colour", "GREY"), AttributeLevel.VARIANT)).isEmpty();
    }

    @Test
    void shouldDescribeOptionsInBothLanguages() {
        JsonNode options = Json.object().put("colour", "GREY");
        assertThat(rules.describe(options, false)).isEqualTo("Grey");
        assertThat(rules.describe(options, true)).isEqualTo("رمادي");
        assertThat(rules.describe(Json.object().put("colour", "BEIGE"), true)).isEqualTo("Beige");
        assertThat(rules.describe(Json.object(), false)).isEmpty();
        assertThat(dimensions.label(Json.object().put("length", 220).put("width", 90).put("height", 85), false))
                .isEqualTo("220 × 90 × 85 cm");
        assertThat(foldable.label(NODES.booleanNode(true), true)).isEqualTo("نعم");
    }

    @Test
    void shouldValidateDefinitions() {
        assertThatThrownBy(() -> new AttributeDefinition("style", "Style", null, AttributeDataType.ENUM,
                AttributeLevel.PRODUCT, null, List.of())).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new AttributeDefinition("style", "Style", null, AttributeDataType.ENUM,
                AttributeLevel.PRODUCT, null, List.of(new AllowedValue("lower", "Lower", null))))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new AttributeDefinition("style", "Style", null, AttributeDataType.TEXT,
                AttributeLevel.PRODUCT, "cm", List.of())).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new AttributeDefinition("style", "Style", null, AttributeDataType.ENUM,
                AttributeLevel.PRODUCT, null, List.of(new AllowedValue("A", "A", null), new AllowedValue("A", "B", null))))
                .isInstanceOf(DomainException.class);
    }

    private void assertInvalid(Map<String, JsonNode> values, AttributeLevel level) {
        assertThatThrownBy(() -> rules.normalize(values, level)).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CatalogErrorCode.INVALID_ATTRIBUTE));
    }
}
