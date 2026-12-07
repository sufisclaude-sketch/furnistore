package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Category tree, attributes and brands, with tenant isolation. */
class CategoryAndBrandIT extends AbstractCatalogServiceIT {

    @Test
    void shouldBuildMoveAndGuardTheTree() throws Exception {
        TestTenant tenant = tenant();
        UUID living = category(tenant, "LIVING", null);
        UUID sofas = category(tenant, "SOFAS", living);
        UUID corner = category(tenant, "CORNER", sofas);
        UUID bedroom = category(tenant, "BEDROOM", null);

        JsonNode tree = json(send("GET", "/api/v1/categories", tenant.clerkToken(), null), 200);
        assertThat(tree).extracting(node -> node.path("category").path("code").asString())
                .containsExactly("BEDROOM", "LIVING");

        // A move takes the subtree along.
        JsonNode moved = json(send("POST", "/api/v1/categories/" + sofas + "/move", tenant.managerToken(),
                Map.of("parentId", bedroom.toString())), 200);
        assertThat(moved.path("parentId").asString()).isEqualTo(bedroom.toString());
        assertThat(json(send("GET", "/api/v1/categories/" + corner, tenant.clerkToken(), null), 200).path("depth").asInt())
                .isEqualTo(3);

        // Not under itself or a descendant; not deeper than 4 levels.
        assertProblem(send("POST", "/api/v1/categories/" + sofas + "/move", tenant.managerToken(),
                Map.of("parentId", corner.toString())), 422, "BUSINESS_RULE_VIOLATION");
        UUID level4 = category(tenant, "LEVEL4", corner);
        assertProblem(send("POST", "/api/v1/categories", tenant.managerToken(),
                Map.of("code", "LEVEL5", "nameEn", "Too deep", "parentId", level4.toString())), 422, "BUSINESS_RULE_VIOLATION");
        assertProblem(send("POST", "/api/v1/categories", tenant.managerToken(),
                Map.of("code", "SOFAS", "nameEn", "Again")), 409, "DUPLICATE_CODE");

        // Optimistic locking.
        assertProblem(send("PUT", "/api/v1/categories/" + living, tenant.managerToken(),
                Map.of("code", "LIVING", "nameEn", "Living room", "version", 7)), 409, "CONCURRENT_MODIFICATION");
    }

    @Test
    void shouldInheritAttributesAndCheckValues() throws Exception {
        TestTenant tenant = tenant();
        UUID living = category(tenant, "LIVING", null);
        UUID sofas = category(tenant, "SOFAS", living);
        UUID material = enumAttribute(tenant, "material", "PRODUCT", "TEAK", "OAK");
        UUID fabric = enumAttribute(tenant, "fabric", "VARIANT", "VELVET", "LINEN");
        attach(tenant, living, material, true);
        attach(tenant, sofas, fabric, false);

        JsonNode attributes = json(send("GET", "/api/v1/categories/" + sofas + "/attributes", tenant.clerkToken(), null), 200);
        assertThat(attributes).extracting(node -> node.path("attribute").path("code").asString())
                .containsExactlyInAnyOrder("material", "fabric");
        assertThat(attributes).filteredOn(node -> node.path("attribute").path("code").asString().equals("material"))
                .singleElement().satisfies(node -> {
                    assertThat(node.path("required").asBoolean()).isTrue();
                    assertThat(node.path("definedOn").asString()).isEqualTo(living.toString());
                });

        assertProblem(send("POST", "/api/v1/products", tenant.managerToken(), Map.of("code", "OSLO", "nameEn", "Oslo",
                "categoryId", sofas.toString(), "taxCategory", "STANDARD", "attributes", Map.of("material", "PLASTIC"))),
                422, "INVALID_ATTRIBUTE");
        assertProblem(send("POST", "/api/v1/products", tenant.managerToken(), Map.of("code", "OSLO", "nameEn", "Oslo",
                "categoryId", sofas.toString(), "taxCategory", "STANDARD", "attributes", Map.of("fabric", "VELVET"))),
                422, "INVALID_ATTRIBUTE");
        assertThat(product(tenant, "OSLO", sofas, Map.of("material", "teak")).path("attributes").path("material")
                .asString()).isEqualTo("TEAK");

        assertProblem(send("POST", "/api/v1/attributes", tenant.managerToken(), Map.of("code", "material",
                "nameEn", "Again", "dataType", "TEXT", "level", "PRODUCT")), 409, "DUPLICATE_CODE");
    }

    @Test
    void shouldManageBrands() throws Exception {
        TestTenant tenant = tenant();
        JsonNode brand = json(send("POST", "/api/v1/brands", tenant.managerToken(),
                Map.of("code", "NORDHOME", "nameEn", "Nordhome", "nameAr", "نوردهوم")), 201);
        JsonNode renamed = json(send("PUT", "/api/v1/brands/" + id(brand), tenant.managerToken(),
                Map.of("code", "NORDHOME", "nameEn", "Nordhome Living", "version", 0)), 200);
        assertThat(renamed.path("nameEn").asString()).isEqualTo("Nordhome Living");
        json(send("POST", "/api/v1/brands/" + id(brand) + "/deactivate", tenant.managerToken(), null), 200);

        UUID category = category(tenant, "BEDS", null);
        assertProblem(send("POST", "/api/v1/products", tenant.managerToken(), Map.of("code", "BED-1", "nameEn", "Bed",
                "categoryId", category.toString(), "brandId", id(brand).toString(), "taxCategory", "STANDARD")),
                422, "BUSINESS_RULE_VIOLATION");
        assertThat(json(send("GET", "/api/v1/brands", tenant.clerkToken(), null), 200)).hasSize(1);
    }

    @Test
    void shouldRequireWritePermission() throws Exception {
        TestTenant tenant = tenant();
        assertProblem(send("POST", "/api/v1/categories", tenant.clerkToken(), Map.of("code", "X", "nameEn", "X")),
                403, "ACCESS_DENIED");
        assertProblem(send("POST", "/api/v1/brands", tenant.financeToken(), Map.of("code", "X", "nameEn", "X")),
                403, "ACCESS_DENIED");
    }

    @Test
    void shouldIsolateTenants() throws Exception {
        TestTenant a = tenant();
        TestTenant b = tenant();
        UUID categoryA = category(a, "SOFAS", null);
        UUID attributeA = enumAttribute(a, "colour", "VARIANT", "GREY");
        JsonNode brandA = json(send("POST", "/api/v1/brands", a.managerToken(), Map.of("code", "OWN", "nameEn", "Own")), 201);

        // B sees none of A's data and cannot change it; the same codes are free in B.
        assertThat(json(send("GET", "/api/v1/categories", b.clerkToken(), null), 200)).isEmpty();
        assertThat(json(send("GET", "/api/v1/attributes", b.clerkToken(), null), 200)).isEmpty();
        assertThat(json(send("GET", "/api/v1/brands", b.clerkToken(), null), 200)).isEmpty();
        assertProblem(send("GET", "/api/v1/categories/" + categoryA, b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/attributes/" + attributeA, b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/brands/" + id(brandA), b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/categories/" + categoryA, b.managerToken(),
                Map.of("code", "SOFAS", "nameEn", "Taken over")), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/categories/" + categoryA + "/deactivate", b.managerToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/brands/" + id(brandA), b.managerToken(),
                Map.of("code", "OWN", "nameEn", "Taken over")), 404, "RESOURCE_NOT_FOUND");
        UUID categoryB = category(b, "SOFAS", null);
        assertProblem(send("PUT", "/api/v1/categories/" + categoryB + "/attributes", b.managerToken(),
                List.of(Map.of("attributeId", attributeA.toString(), "required", true, "sortOrder", 0))),
                422, "BUSINESS_RULE_VIOLATION");
        assertProblem(send("POST", "/api/v1/categories", b.managerToken(),
                Map.of("code", "CHILD", "nameEn", "Child", "parentId", categoryA.toString())), 404, "RESOURCE_NOT_FOUND");
        assertThat(json(send("GET", "/api/v1/categories/" + categoryA, a.clerkToken(), null), 200)
                .path("nameEn").asString()).isEqualTo("Category SOFAS");
    }
}
