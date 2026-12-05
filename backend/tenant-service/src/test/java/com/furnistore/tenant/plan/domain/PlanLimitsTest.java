package com.furnistore.tenant.plan.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlanLimitsTest {

    @Test
    void shouldTreatAMissingLimitAsUnlimited() {
        assertThat(PlanLimits.fits(null, 1_000_000)).isTrue();
        assertThat(PlanLimits.fits(2, 2)).isTrue();
        assertThat(PlanLimits.fits(2, 3)).isFalse();
    }
}
