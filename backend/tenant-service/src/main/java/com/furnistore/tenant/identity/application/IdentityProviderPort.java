package com.furnistore.tenant.identity.application;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Everything tenant-service needs from the identity provider (ADR-0002 §6). Keycloak today; the
 * port keeps the rest of the service free of Keycloak types so another IdP can be plugged in.
 * Every method is idempotent so a failed onboarding or invitation can simply be repeated.
 *
 * @throws IdentityProviderException when the provider cannot be reached or refuses the request
 */
public interface IdentityProviderPort {

    /** Finds the organization carrying {@code tenantId}, or creates it. Returns its id. */
    String ensureOrganization(UUID tenantId, String alias, String name);

    /** The organization carrying {@code tenantId}, if it exists. */
    Optional<String> findOrganization(UUID tenantId);

    /** Finds the user by e-mail, or creates them (enabled, with the given required actions). */
    IdentityUser ensureUser(NewIdentityUser user);

    Optional<IdentityUserProfile> findUser(UUID userId);

    /** Makes the user a member of the organization (no-op if already a member). */
    void addMember(String organizationId, UUID userId);

    /** Removes the user from the organization (no-op if not a member). The user account stays. */
    void removeMember(String organizationId, UUID userId);

    /** The user is a member of the organization. */
    boolean isMember(String organizationId, UUID userId);

    /**
     * E-mails an existing account an invitation to join the organization; the user becomes a member
     * only by accepting it. A pending invitation is sent again with a fresh expiry, an expired one is
     * replaced, so the latest e-mail always holds the only valid link.
     */
    void inviteToOrganization(String organizationId, UUID userId);

    /** Withdraws any invitation of the user to the organization; its link stops working (no-op if none). */
    void cancelInvitation(String organizationId, UUID userId);

    /** The user has enrolled a second factor (TOTP or passkey). */
    boolean hasSecondFactor(UUID userId);

    /** Adds required actions to an existing user. */
    void requireActions(UUID userId, Set<RequiredAction> actions);

    /** E-mails the user a link to complete their pending required actions (set password, ...). */
    void sendSetupEmail(UUID userId, Set<RequiredAction> actions);

    enum RequiredAction {
        UPDATE_PASSWORD, VERIFY_EMAIL, CONFIGURE_TOTP
    }

    record NewIdentityUser(String email, String firstName, String lastName, Set<RequiredAction> requiredActions) {
    }

    /** @param created true when the account was created by this call (false: an existing account) */
    record IdentityUser(UUID id, boolean created) {
    }

    record IdentityUserProfile(UUID id, String email, String firstName, String lastName, boolean enabled,
                               boolean emailVerified) {

        public String displayName() {
            return (firstName + " " + lastName).trim();
        }
    }
}
