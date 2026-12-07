package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import com.furnistore.commons.test.FurniStoreKafka;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Price lists and prices: rules, cost visibility, events and tenant isolation. */
class PricingIT extends AbstractCatalogServiceIT {

    private static Map<String, Object> sar(String amount) {
        return Map.of("amount", amount, "currency", "SAR");
    }

    private static Map<String, Object> price(UUID variantId, String selling, String mrp, String min, String cost) {
        Map<String, Object> price = new LinkedHashMap<>();
        price.put("variantId", variantId.toString());
        price.put("selling", sar(selling));
        price.put("mrp", mrp == null ? null : sar(mrp));
        price.put("minPrice", min == null ? null : sar(min));
        price.put("cost", cost == null ? null : sar(cost));
        return price;
    }

    private UUID retail(TestTenant tenant) throws Exception {
        return id(json(send("GET", "/api/v1/price-lists", tenant.clerkToken(), null), 200).get(0));
    }

    @Test
    void shouldSetPricesAndHideCostFromSalesStaff() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        UUID retail = retail(tenant);

        JsonNode saved = json(send("PUT", "/api/v1/price-lists/" + retail + "/prices", tenant.managerToken(),
                Map.of("prices", List.of(price(sofa.variantId(), "4999", "5499", "4500", "2800")))), 200);
        assertThat(saved.get(0).path("selling").path("amount").asString()).isEqualTo("4999.0000");
        assertThat(saved.get(0).path("cost").path("amount").asString()).isEqualTo("2800.0000");

        JsonNode asClerk = json(send("GET", "/api/v1/variants/" + sofa.variantId() + "/prices", tenant.clerkToken(), null), 200);
        assertThat(asClerk.get(0).path("selling").path("amount").asString()).isEqualTo("4999.0000");
        assertThat(asClerk.get(0).path("cost").isNull() || asClerk.get(0).path("cost").isMissingNode()).isTrue();
        JsonNode listAsClerk = json(send("GET", "/api/v1/price-lists/" + retail + "/prices", tenant.clerkToken(), null), 200);
        assertThat(listAsClerk.path("items").get(0).path("cost").isNull()).isTrue();
        JsonNode detailAsClerk = json(send("GET", "/api/v1/products/" + sofa.productId(), tenant.clerkToken(), null), 200);
        assertThat(detailAsClerk.path("variants").get(0).path("defaultPrice").path("cost").isNull()).isTrue();
        assertThat(detailAsClerk.path("variants").get(0).path("defaultPrice").path("selling").path("amount").asString())
                .isEqualTo("4999.0000");

        JsonNode asFinance = json(send("GET", "/api/v1/variants/" + sofa.variantId() + "/prices", tenant.financeToken(), null), 200);
        assertThat(asFinance.get(0).path("cost").path("amount").asString()).isEqualTo("2800.0000");

        JsonNode till = json(send("GET", "/api/v1/variants?q=OSLO-01", tenant.clerkToken(), null), 200);
        assertThat(till.get(0).path("sellingPrice").path("amount").asString()).isEqualTo("4999.0000");

        // The event carries no cost.
        var events = FurniStoreKafka.await("furnistore.catalog.price.v1",
                record -> record.key().startsWith(tenant.id() + ":"), Duration.ofSeconds(30));
        assertThat(events).singleElement().satisfies(record -> {
            JsonNode body = JSON.readTree(record.value());
            assertThat(body.path("selling").path("amount").asString()).isEqualTo("4999.0000");
            assertThat(body.path("priceListCode").asString()).isEqualTo("RETAIL");
            assertThat(body.has("cost")).isFalse();
            assertThat(record.value()).doesNotContain("2800.0000");
        });

        // Sales staff cannot set prices.
        assertProblem(send("PUT", "/api/v1/price-lists/" + retail + "/prices", tenant.clerkToken(),
                Map.of("prices", List.of(price(sofa.variantId(), "1", null, null, null)))), 403, "ACCESS_DENIED");
    }

    @Test
    void shouldRepriceOnlyWhatChanged() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        Sellable table = sellable(tenant, "BERGEN");
        String path = "/api/v1/price-lists/" + retail(tenant) + "/prices";
        json(send("PUT", path, tenant.managerToken(), Map.of("prices", List.of(
                price(sofa.variantId(), "4999", null, null, "2800"), price(table.variantId(), "1999", null, null, null)))), 200);

        JsonNode second = json(send("PUT", path, tenant.managerToken(), Map.of("prices", List.of(
                price(sofa.variantId(), "4799", null, null, "2800"), price(table.variantId(), "1999", null, null, null)))), 200);
        assertThat(second).hasSize(2);

        JsonNode sofaOnly = json(send("GET", path + "?variantId=" + sofa.variantId(), tenant.clerkToken(), null), 200);
        assertThat(sofaOnly.path("items")).singleElement()
                .satisfies(node -> assertThat(node.path("selling").path("amount").asString()).isEqualTo("4799.0000"));
        assertThat(json(send("GET", path, tenant.clerkToken(), null), 200).path("items")).hasSize(2);

        // Only the changed price is announced again.
        var updates = FurniStoreKafka.await("furnistore.catalog.price.v1", record -> record.key().startsWith(tenant.id() + ":")
                && JSON.readTree(record.value()).path("change").asString().equals("UPDATED"), Duration.ofSeconds(30));
        assertThat(updates).singleElement().satisfies(record ->
                assertThat(JSON.readTree(record.value()).path("variantId").asString()).isEqualTo(sofa.variantId().toString()));
        assertThat(FurniStoreKafka.await("furnistore.catalog.price.v1", record -> record.key().startsWith(tenant.id() + ":")
                        && JSON.readTree(record.value()).path("variantId").asString().equals(table.variantId().toString())
                        && JSON.readTree(record.value()).path("change").asString().equals("UPDATED"), Duration.ofSeconds(3)))
                .as("the unchanged table price").isEmpty();
    }

    @Test
    void shouldEnforcePriceRules() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        String path = "/api/v1/price-lists/" + retail(tenant) + "/prices";

        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices",
                List.of(price(sofa.variantId(), "5999", "5499", null, null)))), 422, "BUSINESS_RULE_VIOLATION");
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices",
                List.of(price(sofa.variantId(), "4999", null, "5000", null)))), 422, "BUSINESS_RULE_VIOLATION");
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices",
                List.of(price(sofa.variantId(), "-1", null, null, null)))), 422, "BUSINESS_RULE_VIOLATION");
        Map<String, Object> inRupees = new LinkedHashMap<>(price(sofa.variantId(), "4999", null, null, null));
        inRupees.put("selling", Map.of("amount", "4999", "currency", "INR"));
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices", List.of(inRupees))), 422, "CURRENCY_MISMATCH");
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices",
                List.of(price(UUID.randomUUID(), "10", null, null, null)))), 422, "BUSINESS_RULE_VIOLATION");
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices", List.of(
                price(sofa.variantId(), "10", null, null, null), price(sofa.variantId(), "11", null, null, null)))),
                400, "VALIDATION_FAILED");

        // All or none: one bad price in a batch saves nothing.
        UUID other = sellable(tenant, "BERGEN").variantId();
        assertProblem(send("PUT", path, tenant.managerToken(), Map.of("prices", List.of(
                price(other, "100", null, null, null), price(sofa.variantId(), "10", "5", null, null)))),
                422, "BUSINESS_RULE_VIOLATION");
        assertThat(json(send("GET", "/api/v1/variants/" + other + "/prices", tenant.clerkToken(), null), 200)).isEmpty();
    }

    @Test
    void shouldSwitchTheDefaultList() throws Exception {
        TestTenant tenant = tenant();
        UUID retail = retail(tenant);
        JsonNode wholesale = json(send("POST", "/api/v1/price-lists", tenant.managerToken(),
                Map.of("code", "WHOLESALE", "nameEn", "Wholesale", "defaultList", true)), 201);
        assertThat(wholesale.path("currency").asString()).isEqualTo("SAR");
        assertThat(wholesale.path("defaultList").asBoolean()).isTrue();
        assertThat(json(send("GET", "/api/v1/price-lists/" + retail, tenant.clerkToken(), null), 200)
                .path("defaultList").asBoolean()).isFalse();
        assertProblem(send("POST", "/api/v1/price-lists/" + id(wholesale) + "/deactivate", tenant.managerToken(), null),
                422, "BUSINESS_RULE_VIOLATION");
        json(send("POST", "/api/v1/price-lists/" + retail + "/deactivate", tenant.managerToken(), null), 200);
        assertProblem(send("POST", "/api/v1/price-lists", tenant.managerToken(),
                Map.of("code", "WHOLESALE", "nameEn", "Again")), 409, "DUPLICATE_CODE");

        // Rename; the code is fixed; the default can only be replaced, not unset.
        String wholesalePath = "/api/v1/price-lists/" + id(wholesale);
        long version = wholesale.path("version").asLong();
        JsonNode renamed = json(send("PUT", wholesalePath, tenant.managerToken(), Map.of("code", "WHOLESALE",
                "nameEn", "Wholesale and trade", "nameAr", "الجملة", "defaultList", true, "version", version)), 200);
        assertThat(renamed.path("nameEn").asString()).isEqualTo("Wholesale and trade");
        assertProblem(send("PUT", wholesalePath, tenant.managerToken(), Map.of("code", "WHOLESALE", "nameEn", "Stale",
                "defaultList", true, "version", version)), 409, "CONCURRENT_MODIFICATION");
        assertProblem(send("PUT", wholesalePath, tenant.managerToken(), Map.of("code", "TRADE", "nameEn", "Trade",
                "defaultList", true, "version", renamed.path("version").asLong())), 400, "VALIDATION_FAILED");
        assertProblem(send("PUT", wholesalePath, tenant.managerToken(), Map.of("code", "WHOLESALE", "nameEn", "Trade",
                "defaultList", false, "version", renamed.path("version").asLong())), 422, "BUSINESS_RULE_VIOLATION");

        // RETAIL back as the default: an inactive list cannot be, a reactivated one can.
        JsonNode retailList = json(send("GET", "/api/v1/price-lists/" + retail, tenant.clerkToken(), null), 200);
        assertProblem(send("PUT", "/api/v1/price-lists/" + retail, tenant.managerToken(), Map.of("code", "RETAIL",
                "nameEn", "Retail", "defaultList", true, "version", retailList.path("version").asLong())),
                422, "BUSINESS_RULE_VIOLATION");
        JsonNode reactivated = json(send("POST", "/api/v1/price-lists/" + retail + "/reactivate", tenant.managerToken(), null), 200);
        assertThat(reactivated.path("active").asBoolean()).isTrue();
        json(send("PUT", "/api/v1/price-lists/" + retail, tenant.managerToken(), Map.of("code", "RETAIL",
                "nameEn", "Retail", "defaultList", true, "version", reactivated.path("version").asLong())), 200);
        assertThat(json(send("GET", wholesalePath, tenant.clerkToken(), null), 200).path("defaultList").asBoolean()).isFalse();
    }

    @Test
    void shouldIsolateTenants() throws Exception {
        TestTenant a = tenant();
        TestTenant b = tenant();
        Sellable sofaA = sellable(a, "OSLO");
        UUID retailA = retail(a);
        json(send("PUT", "/api/v1/price-lists/" + retailA + "/prices", a.managerToken(),
                Map.of("prices", List.of(price(sofaA.variantId(), "4999", null, null, "2800")))), 200);

        assertProblem(send("GET", "/api/v1/price-lists/" + retailA, b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/price-lists/" + retailA + "/prices", b.managerToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("GET", "/api/v1/variants/" + sofaA.variantId() + "/prices", b.managerToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PUT", "/api/v1/price-lists/" + retailA + "/prices", b.managerToken(),
                Map.of("prices", List.of(price(sofaA.variantId(), "1", null, null, null)))), 404, "RESOURCE_NOT_FOUND");
        // B's own list cannot price A's variant.
        assertProblem(send("PUT", "/api/v1/price-lists/" + retail(b) + "/prices", b.managerToken(),
                Map.of("prices", List.of(price(sofaA.variantId(), "1", null, null, null)))), 422, "BUSINESS_RULE_VIOLATION");
        assertThat(json(send("GET", "/api/v1/price-lists", b.clerkToken(), null), 200)).singleElement()
                .satisfies(list -> assertThat(id(list)).isNotEqualTo(retailA));
        assertThat(json(send("GET", "/api/v1/variants/" + sofaA.variantId() + "/prices", a.clerkToken(), null), 200)
                .get(0).path("selling").path("amount").asString()).isEqualTo("4999.0000");
    }
}
