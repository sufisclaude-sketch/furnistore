package com.furnistore.tenant.tenant.domain;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantTest {

    private final Tenant tenant = Tenant.provision(UUID.randomUUID(), "al-noor", "Al Noor Furniture", Country.IN, UUID.randomUUID());

    @Test
    void shouldTakeCurrencyFromTheCountryAndStartProvisioning() {
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.PROVISIONING);
        assertThat(tenant.getCurrency()).isEqualTo("INR");
    }

    @Test
    void shouldRememberTheFailedStepUntilActivated() {
        tenant.fail("ADMIN_ACCOUNT");
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.FAILED);
        assertThat(tenant.getFailedStep()).isEqualTo("ADMIN_ACCOUNT");

        tenant.resumeProvisioning();
        tenant.activate();
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(tenant.getFailedStep()).isNull();
    }

    @Test
    void shouldSuspendAndReactivateOnlyFromTheRightState() {
        assertThatThrownBy(tenant::suspend).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(TenantServiceErrorCode.INVALID_TENANT_STATE));
        tenant.activate();
        tenant.suspend();
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.SUSPENDED);
        assertThatThrownBy(tenant::activate).isInstanceOf(DomainException.class);
        assertThatThrownBy(tenant::resumeProvisioning).isInstanceOf(DomainException.class);
        tenant.reactivate();
        assertThatThrownBy(tenant::reactivate).isInstanceOf(DomainException.class);
    }

    @Test
    void shouldOnlyChangeThePlanOfAnOnboardedTenant() {
        UUID plan = UUID.randomUUID();
        assertThatThrownBy(() -> tenant.changePlan(plan)).isInstanceOf(DomainException.class);
        tenant.activate();
        tenant.changePlan(plan);
        assertThat(tenant.getPlanId()).isEqualTo(plan);
    }

    @Test
    void shouldKnowWhichCountriesNeedAGstStateCode() {
        assertThat(Country.IN.requiresStateCode()).isTrue();
        assertThat(Country.SA.requiresStateCode()).isFalse();
        assertThat(Country.SA.defaultTimezone()).isEqualTo("Asia/Riyadh");
    }
}
