package com.furnistore.tenant.user.domain;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * A user's membership in the tenant. Identity (e-mail, password, second factors) stays in the identity
 * provider; this row keeps only the user id, a display name and the membership state (no PII copied).
 */
@Entity
@Table(name = "tenant_user")
public class TenantUser extends TenantScopedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TenantUserStatus status;

    @Column(name = "invited_at")
    private @Nullable Instant invitedAt;

    @Column(name = "invite_sent_at")
    private @Nullable Instant inviteSentAt;

    @Column(name = "activated_at")
    private @Nullable Instant activatedAt;

    @Column(name = "deactivated_at")
    private @Nullable Instant deactivatedAt;

    protected TenantUser() {
    }

    private TenantUser(UUID userId, String displayName, Instant now) {
        this.userId = userId;
        this.displayName = displayName;
        this.status = TenantUserStatus.INVITED;
        this.invitedAt = now;
    }

    public static TenantUser invite(UUID userId, String displayName, Instant now) {
        return new TenantUser(userId, displayName, now);
    }

    public void inviteSent(Instant now) {
        this.inviteSentAt = now;
    }

    /** First sign-in into the tenant. Returns true if this changed the state. */
    public boolean signedIn(Instant now) {
        if (status != TenantUserStatus.INVITED) {
            return false;
        }
        status = TenantUserStatus.ACTIVE;
        activatedAt = now;
        return true;
    }

    public void deactivate(Instant now) {
        if (status == TenantUserStatus.DEACTIVATED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "The user is already deactivated");
        }
        status = TenantUserStatus.DEACTIVATED;
        deactivatedAt = now;
    }

    /** Back to ACTIVE, or INVITED if the user never signed in. */
    public void reactivate() {
        if (status != TenantUserStatus.DEACTIVATED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Only deactivated users can be reactivated");
        }
        status = activatedAt == null ? TenantUserStatus.INVITED : TenantUserStatus.ACTIVE;
        deactivatedAt = null;
    }

    public void rename(String newDisplayName) {
        this.displayName = newDisplayName;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public TenantUserStatus getStatus() {
        return status;
    }

    public @Nullable Instant getInvitedAt() {
        return invitedAt;
    }

    public @Nullable Instant getInviteSentAt() {
        return inviteSentAt;
    }

    public @Nullable Instant getActivatedAt() {
        return activatedAt;
    }

    public @Nullable Instant getDeactivatedAt() {
        return deactivatedAt;
    }
}
