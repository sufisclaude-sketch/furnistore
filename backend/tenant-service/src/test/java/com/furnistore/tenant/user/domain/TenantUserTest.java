package com.furnistore.tenant.user.domain;

import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantUserTest {

    private final Instant now = Instant.parse("2026-12-05T09:30:00Z");

    @Test
    void shouldBecomeActiveAtTheFirstSignInOnly() {
        TenantUser user = TenantUser.invite(UUID.randomUUID(), "Layla Al-Harbi", now);
        assertThat(user.getStatus()).isEqualTo(TenantUserStatus.INVITED);
        assertThat(user.signedIn(now.plusSeconds(60))).isTrue();
        assertThat(user.signedIn(now.plusSeconds(120))).isFalse();
        assertThat(user.getActivatedAt()).isEqualTo(now.plusSeconds(60));
    }

    @Test
    void shouldReactivateToTheStateBeforeDeactivation() {
        TenantUser neverSignedIn = TenantUser.invite(UUID.randomUUID(), "Omar", now);
        neverSignedIn.deactivate(now);
        neverSignedIn.reactivate();
        assertThat(neverSignedIn.getStatus()).isEqualTo(TenantUserStatus.INVITED);

        TenantUser active = TenantUser.invite(UUID.randomUUID(), "Noura", now);
        active.signedIn(now);
        active.deactivate(now);
        assertThat(active.getDeactivatedAt()).isEqualTo(now);
        assertThatThrownBy(() -> active.deactivate(now)).isInstanceOf(DomainException.class);
        active.reactivate();
        assertThat(active.getStatus()).isEqualTo(TenantUserStatus.ACTIVE);
        assertThat(active.getDeactivatedAt()).isNull();
        assertThatThrownBy(active::reactivate).isInstanceOf(DomainException.class);
    }

    @Test
    void shouldNotTurnADeactivatedUserActiveBySigningIn() {
        TenantUser user = TenantUser.invite(UUID.randomUUID(), "Faisal", now);
        user.deactivate(now);
        assertThat(user.signedIn(now)).isFalse();
        assertThat(user.getStatus()).isEqualTo(TenantUserStatus.DEACTIVATED);
    }
}
