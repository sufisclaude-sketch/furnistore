package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The request examples in the OpenAPI document are what people send first from Swagger UI's
 * "Try it out": they must be accepted. Builds each body the way Swagger UI does (schema example,
 * otherwise the properties' examples) and sends it.
 */
class ApiExamplesIT extends AbstractCatalogServiceIT {

    private JsonNode spec;

    private JsonNode resolve(JsonNode schema) {
        String ref = schema.path("$ref").asString("");
        return ref.isEmpty() ? schema : spec.path("components").path("schemas").path(ref.substring(ref.lastIndexOf('/') + 1));
    }

    private JsonNode example(JsonNode schema) {
        schema = resolve(schema);
        if (schema.has("example")) {
            JsonNode example = schema.get("example");
            return example.isString() && example.asString().strip().startsWith("{") ? JSON.readTree(example.asString()) : example;
        }
        for (String choice : new String[] {"oneOf", "anyOf"}) {
            for (JsonNode option : schema.path(choice)) {
                if (!"null".equals(option.path("type").asString(""))) {
                    return example(option);
                }
            }
        }
        if (schema.has("properties")) {
            ObjectNode object = JsonNodeFactory.instance.objectNode();
            for (Map.Entry<String, JsonNode> property : schema.get("properties").properties()) {
                JsonNode value = example(property.getValue());
                if (value != null) {
                    object.set(property.getKey(), value);
                }
            }
            return object;
        }
        if (schema.has("items")) {
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            JsonNode item = example(schema.get("items"));
            if (item != null) {
                array.add(item);
            }
            return array;
        }
        return null;
    }

    private ObjectNode requestExample(String path) {
        JsonNode schema = spec.path("paths").path(path).path("post").path("requestBody").path("content")
                .path("application/json").path("schema");
        assertThat(schema.isMissingNode()).as("request body of POST " + path).isFalse();
        return (ObjectNode) example(schema);
    }

    @Test
    void shouldAcceptTheDocumentedRequestExamples() throws Exception {
        TestTenant tenant = tenant();
        spec = json(send("GET", "/v3/api-docs/all", null, null), 200);

        assertThat(json(send("POST", "/api/v1/attributes", tenant.managerToken(), requestExample("/api/v1/attributes")), 201)
                .path("code").asString()).isEqualTo("material");
        assertThat(json(send("POST", "/api/v1/brands", tenant.managerToken(), requestExample("/api/v1/brands")), 201)
                .path("active").asBoolean()).isTrue();
        assertThat(json(send("POST", "/api/v1/price-lists", tenant.managerToken(), requestExample("/api/v1/price-lists")), 201)
                .path("currency").asString()).isEqualTo("SAR");
        ObjectNode category = requestExample("/api/v1/categories");
        category.remove("parentId");
        json(send("POST", "/api/v1/categories", tenant.managerToken(), category), 201);

        Sellable sofa = sellable(tenant, "OSLO");
        UUID variantId = sofa.variantId();
        JsonNode withBarcode = json(send("POST", "/api/v1/variants/" + variantId + "/barcodes", tenant.managerToken(),
                requestExample("/api/v1/variants/{variantId}/barcodes")), 201);
        assertThat(withBarcode.path("barcodes")).isNotEmpty();
    }
}
