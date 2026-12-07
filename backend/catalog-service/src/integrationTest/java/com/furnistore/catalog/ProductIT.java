package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import com.furnistore.commons.messaging.CloudEventHeaders;
import com.furnistore.commons.test.FurniStoreKafka;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Products, variants, barcodes and search, with the SKU limit, events and tenant isolation. */
class ProductIT extends AbstractCatalogServiceIT {

    @Test
    void shouldActivateOnlyACompleteProduct() throws Exception {
        TestTenant tenant = tenant();
        UUID sofas = category(tenant, "SOFAS", null);
        attach(tenant, sofas, enumAttribute(tenant, "material", "PRODUCT", "TEAK", "OAK"), true);
        attach(tenant, sofas, enumAttribute(tenant, "colour", "VARIANT", "GREY", "BEIGE"), true);
        JsonNode product = product(tenant, "OSLO-3S", sofas, Map.of());
        UUID productId = id(product);
        assertThat(product.path("status").asString()).isEqualTo("DRAFT");

        HttpResponse<String> incomplete = send("POST", "/api/v1/products/" + productId + "/activate", tenant.managerToken(), null);
        assertProblem(incomplete, 422, "BUSINESS_RULE_VIOLATION");
        assertThat(JSON.readTree(incomplete.body()).path("detail").asString()).contains("active variant", "material");

        assertProblem(addVariant(tenant, productId, "OSLO-3S-X", Map.of()), 422, "INVALID_ATTRIBUTE");
        JsonNode grey = json(addVariant(tenant, productId, "oslo-3s-gry", Map.of("colour", "grey")), 201);
        assertThat(grey.path("sku").asString()).isEqualTo("OSLO-3S-GRY");
        assertThat(grey.path("optionsLabelEn").asString()).isEqualTo("Grey");
        assertProblem(addVariant(tenant, productId, "OSLO-3S-GRY2", Map.of("colour", "GREY")), 409, "DUPLICATE_VARIANT");
        assertProblem(addVariant(tenant, productId, "Oslo-3S-Gry", Map.of("colour", "BEIGE")), 409, "DUPLICATE_SKU");

        Map<String, Object> update = new LinkedHashMap<>();
        update.put("code", "OSLO-3S");
        update.put("nameEn", "Oslo 3-seater sofa");
        update.put("categoryId", sofas.toString());
        update.put("taxCategory", "STANDARD");
        update.put("attributes", Map.of("material", "TEAK"));
        update.put("version", 0);
        json(send("PUT", "/api/v1/products/" + productId, tenant.managerToken(), update), 200);
        JsonNode active = json(send("POST", "/api/v1/products/" + productId + "/activate", tenant.managerToken(), null), 200);
        assertThat(active.path("status").asString()).isEqualTo("ACTIVE");

        // An active product must stay complete.
        update.put("attributes", Map.of());
        update.put("version", active.path("version").asLong());
        assertProblem(send("PUT", "/api/v1/products/" + productId, tenant.managerToken(), update), 422, "BUSINESS_RULE_VIOLATION");

        json(send("POST", "/api/v1/products/" + productId + "/discontinue", tenant.managerToken(), null), 200);
        assertThat(json(send("GET", "/api/v1/variants/" + id(grey), tenant.clerkToken(), null), 200)
                .path("status").asString()).isEqualTo("DISCONTINUED");
        assertProblem(addVariant(tenant, productId, "OSLO-3S-BEI", Map.of("colour", "BEIGE")), 409, "INVALID_PRODUCT_STATE");
        assertProblem(send("POST", "/api/v1/variants/" + id(grey) + "/reactivate", tenant.managerToken(), null),
                409, "INVALID_PRODUCT_STATE");
        json(send("POST", "/api/v1/products/" + productId + "/reactivate", tenant.managerToken(), null), 200);
        json(send("POST", "/api/v1/variants/" + id(grey) + "/reactivate", tenant.managerToken(), null), 200);
    }

    @Test
    void shouldRequireHsnCodeInIndia() throws Exception {
        TestTenant tenant = tenant("IN", "INR", null);
        UUID beds = category(tenant, "BEDS", null);
        UUID productId = id(product(tenant, "KING-BED", beds, Map.of()));
        variant(tenant, productId, "KING-BED-WAL", Map.of());

        HttpResponse<String> refused = send("POST", "/api/v1/products/" + productId + "/activate", tenant.managerToken(), null);
        assertProblem(refused, 422, "BUSINESS_RULE_VIOLATION");
        assertThat(JSON.readTree(refused.body()).path("detail").asString()).contains("HSN");

        json(send("PUT", "/api/v1/products/" + productId, tenant.managerToken(), Map.of("code", "KING-BED",
                "nameEn", "King bed", "categoryId", beds.toString(), "taxCategory", "STANDARD",
                "hsnSacCode", "94035000")), 200);
        json(send("POST", "/api/v1/products/" + productId + "/activate", tenant.managerToken(), null), 200);
    }

    @Test
    void shouldValidateGenerateAndScanBarcodes() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        String path = "/api/v1/variants/" + sofa.variantId() + "/barcodes";

        JsonNode withEan = json(send("POST", path, tenant.managerToken(), Map.of("value", "4006381333931", "type", "EAN13")), 201);
        assertThat(withEan.path("barcodes")).singleElement().satisfies(barcode -> assertThat(barcode.path("primary").asBoolean()).isTrue());
        assertProblem(send("POST", path, tenant.managerToken(), Map.of("value", "4006381333932", "type", "EAN13")),
                400, "VALIDATION_FAILED");
        assertProblem(send("POST", path, tenant.managerToken(), Map.of("value", "4006381333931", "type", "EAN13")),
                409, "DUPLICATE_BARCODE");

        JsonNode withInternal = json(send("POST", path, tenant.managerToken(), Map.of("type", "INTERNAL")), 201);
        JsonNode internal = withInternal.path("barcodes").get(1);
        assertThat(internal.path("value").asString()).startsWith("20").hasSize(13);
        assertThat(internal.path("primary").asBoolean()).isFalse();
        String second = json(send("POST", path, tenant.managerToken(), Map.of("type", "INTERNAL")), 201)
                .path("barcodes").get(2).path("value").asString();
        assertThat(second).isNotEqualTo(internal.path("value").asString());

        JsonNode scanned = json(send("GET", "/api/v1/barcodes/" + internal.path("value").asString(), tenant.clerkToken(), null), 200);
        assertThat(scanned.path("sku").asString()).isEqualTo("OSLO-01");
        assertThat(scanned.path("sellable").asBoolean()).isTrue();
        assertThat(scanned.path("primaryBarcode").asString()).isEqualTo("4006381333931");
        assertProblem(send("GET", "/api/v1/barcodes/0000000000000", tenant.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");

        // Removing the primary barcode promotes the next one.
        String primaryId = withEan.path("barcodes").get(0).path("id").asString();
        JsonNode after = json(send("DELETE", path + "/" + primaryId, tenant.managerToken(), null), 200);
        assertThat(after.path("barcodes")).hasSize(2);
        assertThat(after.path("barcodes").get(0).path("primary").asBoolean()).isTrue();
    }

    @Test
    void shouldSearchByWordsSkuBarcodeCategoryAndAttributes() throws Exception {
        TestTenant tenant = tenant();
        UUID living = category(tenant, "LIVING", null);
        UUID sofas = category(tenant, "SOFAS", living);
        UUID tables = category(tenant, "TABLES", living);
        attach(tenant, living, enumAttribute(tenant, "material", "PRODUCT", "TEAK", "OAK"), false);
        attach(tenant, sofas, enumAttribute(tenant, "fabric", "VARIANT", "VELVET", "LINEN"), false);
        UUID oslo = id(product(tenant, "OSLO-3S", "Oslo 3-seater sofa", sofas, Map.of("material", "TEAK")));
        variant(tenant, oslo, "OSLO-3S-VEL", Map.of("fabric", "VELVET"));
        UUID bergen = id(product(tenant, "BERGEN-2S", "Bergen 2-seater sofa", sofas, Map.of("material", "OAK")));
        variant(tenant, bergen, "BERGEN-2S-LIN", Map.of("fabric", "LINEN"));
        UUID table = id(product(tenant, "DINING-6", "Dining table for six", tables, Map.of("material", "TEAK")));

        assertThat(codes(tenant, "q=oslo")).containsExactly("OSLO-3S");
        assertThat(codes(tenant, "q=" + encode("sofa ber"))).containsExactly("BERGEN-2S");
        assertThat(codes(tenant, "q=" + encode("كنبة"))).containsExactlyInAnyOrder("OSLO-3S", "BERGEN-2S", "DINING-6");
        assertThat(codes(tenant, "q=velvet")).containsExactly("OSLO-3S");
        assertThat(codes(tenant, "q=bergen-2s-lin")).containsExactly("BERGEN-2S");
        assertThat(codes(tenant, "q=" + encode("sofas') or 1=1 --"))).isEmpty();
        assertThat(codes(tenant, "categoryId=" + living + "&sort=code,asc")).containsExactly("BERGEN-2S", "DINING-6", "OSLO-3S");
        assertThat(codes(tenant, "categoryId=" + tables)).containsExactly("DINING-6");
        assertThat(codes(tenant, "attr.material=teak&sort=code,desc")).containsExactly("OSLO-3S", "DINING-6");
        assertThat(codes(tenant, "attr.fabric=LINEN")).containsExactly("BERGEN-2S");
        assertThat(codes(tenant, "status=ACTIVE")).isEmpty();
        assertProblem(send("GET", "/api/v1/products?attr.legs=4", tenant.clerkToken(), null), 422, "INVALID_ATTRIBUTE");
        assertProblem(send("GET", "/api/v1/products?sort=secret", tenant.clerkToken(), null), 400, "VALIDATION_FAILED");
        assertProblem(send("GET", "/api/v1/products?size=201", tenant.clerkToken(), null), 400, "VALIDATION_FAILED");

        JsonNode page = json(send("GET", "/api/v1/products?q=oslo", tenant.clerkToken(), null), 200);
        assertThat(page.path("items").get(0).path("categoryNameEn").asString()).isEqualTo("Category SOFAS");
        assertThat(page.path("items").get(0).path("activeVariants").asInt()).isEqualTo(1);
        assertThat(page.path("totalElements").asLong()).isEqualTo(1);

        // Renaming a category re-indexes its products.
        json(send("PUT", "/api/v1/categories/" + living, tenant.managerToken(),
                Map.of("code", "LIVING", "nameEn", "Majlis")), 200);
        assertThat(codes(tenant, "q=majlis")).hasSize(3);

        // Till search: sellable variants only by default.
        json(send("POST", "/api/v1/products/" + oslo + "/activate", tenant.managerToken(), null), 200);
        JsonNode till = json(send("GET", "/api/v1/variants?q=velvet", tenant.clerkToken(), null), 200);
        assertThat(till).singleElement().satisfies(hit -> {
            assertThat(hit.path("sku").asString()).isEqualTo("OSLO-3S-VEL");
            assertThat(hit.path("optionsLabelEn").asString()).isEqualTo("Velvet");
        });
        assertThat(json(send("GET", "/api/v1/variants?q=bergen", tenant.clerkToken(), null), 200)).isEmpty();
        assertThat(json(send("GET", "/api/v1/variants?q=bergen&sellableOnly=false", tenant.clerkToken(), null), 200))
                .hasSize(1);
        assertThat(table).isNotNull();
    }

    @Test
    void shouldLetExactlyOneConcurrentRequestTakeTheLastSku() throws Exception {
        TestTenant tenant = tenant("SA", "SAR", 3);
        UUID category = category(tenant, "CUSHIONS", null);
        String[] colours = {"RED", "BLUE", "GREEN", "GREY", "BEIGE", "BLACK", "WHITE", "NAVY"};
        attach(tenant, category, enumAttribute(tenant, "colour", "VARIANT", colours), true);
        UUID productId = id(product(tenant, "CUSHION", category, Map.of()));
        UUID first = variant(tenant, productId, "CUSHION-01", Map.of("colour", colours[0]));
        variant(tenant, productId, "CUSHION-02", Map.of("colour", colours[1]));

        List<Integer> statuses = concurrently(5, index -> addVariant(tenant, productId, "CUSHION-1" + index,
                Map.of("colour", colours[2 + index])).statusCode());

        assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 409).hasSize(4);
        assertProblem(addVariant(tenant, productId, "CUSHION-99", Map.of("colour", colours[7])), 409, "PLAN_LIMIT_REACHED");
        json(send("POST", "/api/v1/variants/" + first + "/discontinue", tenant.managerToken(), null), 200);
        json(addVariant(tenant, productId, "CUSHION-99", Map.of("colour", colours[7])), 201);
        assertProblem(send("POST", "/api/v1/variants/" + first + "/reactivate", tenant.managerToken(), null),
                409, "PLAN_LIMIT_REACHED");
    }

    @Test
    void shouldPublishVariantAndProductChanges() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "EVT");
        json(send("POST", "/api/v1/variants/" + sofa.variantId() + "/barcodes", tenant.managerToken(),
                Map.of("type", "INTERNAL")), 201);

        var variantEvents = FurniStoreKafka.await("furnistore.catalog.variant.v1",
                record -> (tenant.id() + ":" + sofa.variantId()).equals(record.key())
                        && JSON.readTree(record.value()).path("barcodes").size() == 1,
                Duration.ofSeconds(30));
        assertThat(variantEvents).singleElement().satisfies(record -> {
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.TYPE)).isEqualTo("com.furnistore.catalog.variant.changed.v1");
            assertThat(FurniStoreKafka.header(record, CloudEventHeaders.TENANT_ID)).isEqualTo(tenant.id().toString());
            JsonNode body = JSON.readTree(record.value());
            assertThat(body.path("change").asString()).isEqualTo("UPDATED");
            assertThat(body.path("sku").asString()).isEqualTo("EVT-01");
            assertThat(body.path("sellable").asBoolean()).isTrue();
            assertThat(body.path("trackingMode").asString()).isEqualTo("SERIALIZED");
            assertThat(body.path("categoryId").asString()).isEqualTo(sofa.categoryId().toString());
            assertThat(body.path("primaryBarcode").asString()).startsWith("20");
        });
        var productEvents = FurniStoreKafka.await("furnistore.catalog.product.v1",
                record -> (tenant.id() + ":" + sofa.productId()).equals(record.key())
                        && JSON.readTree(record.value()).path("change").asString().equals("ACTIVATED"),
                Duration.ofSeconds(30));
        assertThat(productEvents).hasSize(1);
    }

    @Test
    void shouldIsolateTenants() throws Exception {
        TestTenant a = tenant();
        TestTenant b = tenant();
        Sellable sofaA = sellable(a, "OSLO");
        String barcode = json(send("POST", "/api/v1/variants/" + sofaA.variantId() + "/barcodes", a.managerToken(),
                Map.of("type", "INTERNAL")), 201).path("barcodes").get(0).path("value").asString();

        assertProblem(send("GET", "/api/v1/products/" + sofaA.productId(), b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/products/" + sofaA.productId() + "/variants", b.clerkToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/variants/" + sofaA.variantId(), b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/barcodes/" + barcode, b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertThat(json(send("GET", "/api/v1/products?q=oslo", b.clerkToken(), null), 200).path("items")).isEmpty();
        assertThat(json(send("GET", "/api/v1/variants?q=OSLO-01", b.clerkToken(), null), 200)).isEmpty();
        assertProblem(addVariant(b, sofaA.productId(), "STOLEN-01", Map.of()), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/products/" + sofaA.productId(), b.managerToken(), Map.of("code", "OSLO",
                "nameEn", "Taken over", "categoryId", sofaA.categoryId().toString(), "taxCategory", "STANDARD")),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/products/" + sofaA.productId() + "/discontinue", b.managerToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("POST", "/api/v1/variants/" + sofaA.variantId() + "/barcodes", b.managerToken(),
                Map.of("type", "INTERNAL")), 404, "RESOURCE_NOT_FOUND");
        // A's category cannot hold B's product.
        assertProblem(send("POST", "/api/v1/products", b.managerToken(), Map.of("code", "OSLO", "nameEn", "Oslo",
                "categoryId", sofaA.categoryId().toString(), "taxCategory", "STANDARD")), 404, "RESOURCE_NOT_FOUND");

        // Codes, SKUs and barcodes are unique per tenant only.
        Sellable sofaB = sellable(b, "OSLO");
        json(send("POST", "/api/v1/variants/" + sofaB.variantId() + "/barcodes", b.managerToken(),
                Map.of("value", barcode, "type", "INTERNAL")), 201);
        assertThat(json(send("GET", "/api/v1/barcodes/" + barcode, b.clerkToken(), null), 200).path("variantId").asString())
                .isEqualTo(sofaB.variantId().toString());
        assertThat(json(send("GET", "/api/v1/barcodes/" + barcode, a.clerkToken(), null), 200).path("variantId").asString())
                .isEqualTo(sofaA.variantId().toString());
    }

    private List<String> codes(TestTenant tenant, String query) throws Exception {
        JsonNode page = json(send("GET", "/api/v1/products?" + query, tenant.clerkToken(), null), 200);
        return page.path("items").valueStream().map(item -> item.path("code").asString()).toList();
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
