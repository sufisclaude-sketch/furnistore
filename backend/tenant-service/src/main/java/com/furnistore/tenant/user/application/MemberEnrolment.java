package com.furnistore.tenant.user.application;

import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import com.furnistore.tenant.identity.application.IdentityProviderPort.NewIdentityUser;
import com.furnistore.tenant.identity.application.IdentityProviderPort.RequiredAction;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * How a person gets into a tenant's organization in the identity provider, decided in one place for
 * invitations, the first administrator at onboarding, resends and reactivation:
 *
 * <ul>
 *   <li><b>An account that can already sign in</b> (e-mail verified, e.g. someone who works for
 *       another tenant) gets an <b>organization invitation</b>. They become a member only by
 *       accepting it, so nobody joins a company without agreeing. A missing second factor that the
 *       roles need is set as a required action, which the identity provider asks for at sign-in.</li>
 *   <li><b>A new account, or one that never finished set-up</b>, becomes a member straight away and
 *       gets the <b>set-up e-mail</b> (set password, verify e-mail, enrol TOTP when needed).</li>
 * </ul>
 *
 * <p>{@link #prepare} does the identity-provider work that must precede the database write;
 * {@link #deliver} sends the e-mail after it. Both are idempotent, like the port.
 */
@Component
public class MemberEnrolment {

    private static final Set<RequiredAction> ACCOUNT_SETUP = EnumSet.of(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL);

    private final IdentityProviderPort identity;

    MemberEnrolment(IdentityProviderPort identity) {
        this.identity = identity;
    }

    public enum Delivery {
        /** Organization invitation; membership starts when the person accepts it. */
        INVITATION,
        /** Membership added; the set-up e-mail completes the account. */
        SETUP_EMAIL,
        /** Already a member with nothing left to set up. */
        NONE
    }

    /**
     * @param newAccount   the account was created by this enrolment
     * @param setupActions actions of the set-up e-mail ({@link Delivery#SETUP_EMAIL} only)
     */
    public record Enrolment(UUID userId, boolean newAccount, Delivery delivery, Set<RequiredAction> setupActions) {

        public Enrolment {
            setupActions = setupActions.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(setupActions));
        }
    }

    /** Finds the person's account by e-mail, or creates it with the set-up actions their roles need. */
    public IdentityProviderPort.IdentityUser account(String email, String firstName, String lastName,
                                                     boolean needsSecondFactor) {
        return identity.ensureUser(new NewIdentityUser(email, firstName, lastName, setupActions(needsSecondFactor)));
    }

    /** Prepares the way into the organization for an account from {@link #account}. */
    public Enrolment prepare(String organizationId, IdentityProviderPort.IdentityUser account, boolean needsSecondFactor) {
        if (account.created()) {
            identity.addMember(organizationId, account.id());
            return new Enrolment(account.id(), true, Delivery.SETUP_EMAIL, setupActions(needsSecondFactor));
        }
        return prepare(organizationId, account.id(), needsSecondFactor);
    }

    /** Prepares an existing account's way into the organization (resend, reactivation). */
    public Enrolment prepare(String organizationId, UUID userId, boolean needsSecondFactor) {
        IdentityProviderPort.IdentityUserProfile profile = identity.findUser(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User"));
        boolean missingSecondFactor = needsSecondFactor && !identity.hasSecondFactor(userId);
        if (!profile.emailVerified()) {
            identity.addMember(organizationId, userId);
            return new Enrolment(userId, false, Delivery.SETUP_EMAIL, setupActions(missingSecondFactor));
        }
        if (missingSecondFactor) {
            identity.requireActions(userId, EnumSet.of(RequiredAction.CONFIGURE_TOTP));
        }
        if (!identity.isMember(organizationId, userId)) {
            return new Enrolment(userId, false, Delivery.INVITATION, Set.of());
        }
        return missingSecondFactor
                ? new Enrolment(userId, false, Delivery.SETUP_EMAIL, EnumSet.of(RequiredAction.CONFIGURE_TOTP))
                : new Enrolment(userId, false, Delivery.NONE, Set.of());
    }

    /** Sends the invitation or the set-up e-mail. Returns false when there was nothing to send. */
    public boolean deliver(String organizationId, Enrolment enrolment) {
        switch (enrolment.delivery()) {
            case INVITATION -> identity.inviteToOrganization(organizationId, enrolment.userId());
            case SETUP_EMAIL -> identity.sendSetupEmail(enrolment.userId(), enrolment.setupActions());
            case NONE -> {
                return false;
            }
        }
        return true;
    }

    private static Set<RequiredAction> setupActions(boolean secondFactor) {
        Set<RequiredAction> actions = EnumSet.copyOf(ACCOUNT_SETUP);
        if (secondFactor) {
            actions.add(RequiredAction.CONFIGURE_TOTP);
        }
        return actions;
    }
}
