package com.furnistore.catalog.product.domain;

import com.furnistore.catalog.shared.domain.CatalogErrorCode;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    private static ProductDetails details(String hsn) {
        return new ProductDetails("Oslo 3-seater sofa", "كنبة أوسلو", null, null, UUID.randomUUID(), null,
                TaxCategory.STANDARD, hsn, Json.object().put("material", "TEAK"));
    }

    @Test
    void shouldGoFromDraftToActiveToDiscontinuedAndBackToDraft() {
        Product product = new Product("OSLO-3S", details(null));
        assertThat(product.getStatus()).isEqualTo(ProductStatus.DRAFT);
        product.activate();
        assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        product.discontinue();
        assertThat(product.getStatus()).isEqualTo(ProductStatus.DISCONTINUED);
        product.reactivate();
        assertThat(product.getStatus()).isEqualTo(ProductStatus.DRAFT);
        assertThat(product.getAttributes().path("material").asString()).isEqualTo("TEAK");
    }

    @Test
    void shouldRefuseChangesAndNewVariantsWhenDiscontinued() {
        Product product = new Product("OSLO-3S", details(null));
        product.discontinue();
        assertState(() -> product.update(details(null)));
        assertState(product::requireOpen);
        assertState(product::discontinue);
        assertState(product::activate);
    }

    @Test
    void shouldRejectMalformedHsnCode() {
        assertThatThrownBy(() -> new Product("OSLO-3S", details("94A1")))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        assertThat(new Product("OSLO-3S", details("94016100")).getHsnSacCode()).isEqualTo("94016100");
    }

    @Test
    void shouldRefuseTrackingModeChangeOnlyWhenLocked() {
        ProductVariant variant = new ProductVariant(UUID.randomUUID(), "OSLO-3S-GRY", Json.object(),
                TrackingMode.SERIALIZED, Uom.EA);
        variant.update(Json.object().put("colour", "GREY"), TrackingMode.QUANTITY, Uom.SET);
        assertThat(variant.getTrackingMode()).isEqualTo(TrackingMode.QUANTITY);
        assertThat(variant.getOptionsKey()).isEqualTo("{\"colour\":\"GREY\"}");
        variant.discontinue();
        assertThat(variant.isActive()).isFalse();
        variant.reactivate();
        assertThat(variant.isActive()).isTrue();
    }

    private static void assertState(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CatalogErrorCode.INVALID_PRODUCT_STATE));
    }
}
