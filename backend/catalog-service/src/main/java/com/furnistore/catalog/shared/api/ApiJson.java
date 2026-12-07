package com.furnistore.catalog.shared.api;

import com.furnistore.catalog.shared.domain.Json;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;

/** Attribute and option values on the wire are plain JSON objects ({@code {"material": "TEAK"}}). */
public final class ApiJson {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private ApiJson() {
    }

    public static Map<String, Object> toMap(@Nullable JsonNode node) {
        return node == null ? Map.of() : Json.MAPPER.convertValue(node, MAP);
    }

    public static Map<String, JsonNode> toNodes(@Nullable Map<String, Object> values) {
        Map<String, JsonNode> nodes = new LinkedHashMap<>();
        if (values != null) {
            values.forEach((key, value) -> nodes.put(key, Json.MAPPER.valueToTree(value)));
        }
        return nodes;
    }
}
