package com.furnistore.tenant.user.application;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.error.ResourceNotFoundException;
import com.furnistore.commons.data.audit.AuditTrail;
import com.furnistore.commons.security.BuiltInRole;
import com.furnistore.commons.security.TenantContext;
import com.furnistore.tenant.access.api.event.AccessChanged;
import com.furnistore.tenant.access.application.AccessService;
import com.furnistore.tenant.access.application.RoleService;
import com.furnistore.tenant.identity.application.IdentityProviderException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import com.furnistore.tenant.identity.application.IdentityProviderPort.RequiredAction;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.application.UsageCounter;
import com.furnistore.tenant.user.domain.TenantUser;
import com.furnistore.tenant.user.domain.TenantUserRepository;
import com.furnistore.tenant.user.domain.TenantUserStatus;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Members of the tenant: invitation, set-up e-mail, deactivation and reactivation, role assignment.
 *
 * <p>Identity-provider calls happen outside database transactions (they are slow and cannot roll
 * back) and are idempotent, so a failed invitation can simply be sent again. The order is chosen so
 * a failure never leaves someone with more access than intended: membership is added before the
 * roles are written, and removed only after the roles are revoked.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final Set<RequiredAction> NEW_ACCOUNT = EnumSet.of(RequiredAction.UPDATE_PASSWORD, RequiredAction.VERIFY_EMAIL);

    private final TenantUserRepository users;
    private final RoleService roles;
    private final AccessService access;
    private final TenantService tenants;
    private final IdentityProviderPort identity;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public UserService(TenantUserRepository users, RoleService roles, AccessService access, TenantService tenants,
                       IdentityProviderPort identity, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.users = users;
        this.roles = roles;
        this.access = access;
        this.tenants = tenants;
        this.identity = identity;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** @param email from the identity provider; only filled for a single user, null in lists */
    public record UserView(UUID userId, String displayName, TenantUserStatus status, @Nullable String email,
                           @Nullable Instant invitedAt, @Nullable Instant inviteSentAt, @Nullable Instant activatedAt,
                           @Nullable Instant deactivatedAt, List<RoleService.Assignment> roles, long version) {
    }

    public record InviteCommand(String email, String firstName, String lastName, List<RoleService.Assignment> roles) {
    }

    @Transactional(readOnly = true)
    public Page<UserView> list(@Nullable TenantUserStatus status, Pageable pageable) {
        Page<TenantUser> page = status == null ? users.findAll(pageable) : users.findByStatus(status, pageable);
        return page.map(user -> view(user, null));
    }

    public UserView get(UUID userId) {
        UserView view = Objects.requireNonNull(tx.execute(status -> view(require(userId), null)));
        String email = null;
        try {
            email = identity.findUser(userId).map(IdentityProviderPort.IdentityUserProfile::email).orElse(null);
        } catch (IdentityProviderException e) {
            log.warn("E-mail of user {} not available: {}", userId, e.getMessage());
        }
        return withEmail(view, email);
    }

    /**
     * Invites someone by e-mail. A new account gets a set-up e-mail (set password, verify e-mail and, for
     * roles with administrative permissions, enrol a second factor). An existing account (the person
     * works for another tenant too) keeps its password and is only asked to enrol a second factor if
     * the new roles need one.
     */
    public UserView invite(InviteCommand command) {
        tenants.requireCapacityForOneMore(UsageCounter.Resource.USERS);
        roles.checkAssignable(command.roles());
        boolean needsMfa = roles.grantsMfaPermission(command.roles());
        Set<RequiredAction> newAccountActions = EnumSet.copyOf(NEW_ACCOUNT);
        if (needsMfa) {
            newAccountActions.add(RequiredAction.CONFIGURE_TOTP);
        }
        IdentityProviderPort.IdentityUser account = identity.ensureUser(new IdentityProviderPort.NewIdentityUser(
                command.email(), command.firstName(), command.lastName(), newAccountActions));
        UUID userId = account.id();
        users.findByUserId(userId).ifPresent(existing -> {
            throw new DomainException(TenantServiceErrorCode.USER_ALREADY_MEMBER,
                    existing.getStatus() == TenantUserStatus.DEACTIVATED
                            ? "This person was deactivated; reactivate them instead"
                            : "This person is already a member");
        });

        Set<RequiredAction> pending = account.created() ? newAccountActions : EnumSet.noneOf(RequiredAction.class);
        if (!account.created() && needsMfa && !identity.hasSecondFactor(userId)) {
            pending.add(RequiredAction.CONFIGURE_TOTP);
            identity.requireActions(userId, pending);
        }
        identity.addMember(tenants.organizationId(), userId);

        String displayName = (command.firstName() + " " + command.lastName()).trim();
        tx.executeWithoutResult(status -> {
            users.save(TenantUser.invite(userId, displayName, Instant.now()));
            roles.replaceAssignments(userId, command.roles());
            audit.record("user.invited", "TenantUser", userId.toString(), Map.of(
                    "roles", command.roles().stream().map(RoleService.Assignment::roleCode).sorted().toList(),
                    "newAccount", account.created()));
        });
        if (!pending.isEmpty()) {
            sendSetupEmailBestEffort(userId, pending);
        }
        return get(userId);
    }

    /** Sends the set-up e-mail again (the link expires after 72 hours). */
    public UserView resendInvite(UUID userId) {
        TenantUser user = Objects.requireNonNull(tx.execute(status -> require(userId)));
        if (user.getStatus() != TenantUserStatus.INVITED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Only invited users get a set-up e-mail");
        }
        IdentityProviderPort.IdentityUserProfile profile = identity.findUser(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User"));
        Set<RequiredAction> actions = EnumSet.noneOf(RequiredAction.class);
        if (!profile.emailVerified()) {
            actions.addAll(NEW_ACCOUNT);
        }
        if (roles.grantsMfaPermission(roles.assignmentsOf(userId)) && !identity.hasSecondFactor(userId)) {
            actions.add(RequiredAction.CONFIGURE_TOTP);
        }
        if (actions.isEmpty()) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE,
                    "Nothing to set up: the user can already sign in");
        }
        identity.sendSetupEmail(userId, actions);
        markInviteSent(userId);
        return get(userId);
    }

    /**
     * Ends the membership: roles are revoked (only roles the caller could grant), then the user is
     * removed from the tenant's organization so they can no longer sign in to it. The account stays;
     * the person may work for other tenants. Repeating the call finishes a half-done deactivation.
     */
    public UserView deactivate(UUID userId) {
        if (userId.equals(TenantContext.require().userId())) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "You cannot deactivate yourself");
        }
        tx.executeWithoutResult(status -> {
            TenantUser user = require(userId);
            if (user.getStatus() != TenantUserStatus.DEACTIVATED) {
                roles.revokeAll(userId, AccessChanged.Reason.USER_DEACTIVATED);
                user.deactivate(Instant.now());
                users.save(user);
                audit.record("user.deactivated", "TenantUser", userId.toString(), Map.of());
            }
        });
        identity.removeMember(tenants.organizationId(), userId);
        return get(userId);
    }

    /** Restores the membership without roles; assign roles again afterwards. Counts against the plan. */
    public UserView reactivate(UUID userId) {
        TenantUser user = Objects.requireNonNull(tx.execute(status -> require(userId)));
        if (user.getStatus() != TenantUserStatus.DEACTIVATED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Only deactivated users can be reactivated");
        }
        tenants.requireCapacityForOneMore(UsageCounter.Resource.USERS);
        identity.addMember(tenants.organizationId(), userId);
        tx.executeWithoutResult(status -> {
            TenantUser current = require(userId);
            current.reactivate();
            users.save(current);
            audit.record("user.reactivated", "TenantUser", userId.toString(), Map.of());
        });
        return get(userId);
    }

    @Transactional(readOnly = true)
    public List<RoleService.Assignment> rolesOf(UUID userId) {
        require(userId);
        return roles.assignmentsOf(userId);
    }

    @Transactional
    public List<RoleService.Assignment> replaceRoles(UUID userId, List<RoleService.Assignment> assignments) {
        TenantUser user = require(userId);
        if (user.getStatus() == TenantUserStatus.DEACTIVATED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Reactivate the user first");
        }
        List<RoleService.Assignment> result = roles.replaceAssignments(userId, assignments);
        audit.record("user.roles.changed", "TenantUser", userId.toString(),
                Map.of("roles", result.stream().map(RoleService.Assignment::roleCode).sorted().toList()));
        return result;
    }

    /** First sign-in into the tenant turns an invitation into an active membership. */
    @Transactional
    public void markSignedIn(UUID userId) {
        users.findByUserId(userId).filter(user -> user.signedIn(Instant.now())).ifPresent(user -> {
            users.save(user);
            audit.record("user.activated", "TenantUser", userId.toString(), Map.of());
        });
    }

    /** Onboarding: the tenant's first administrator (idempotent, no escalation check: the platform acts). */
    @Transactional
    public void addFirstAdmin(UUID userId, String displayName) {
        addMember(userId, displayName, BuiltInRole.TENANT_ADMIN.name());
    }

    /**
     * Makes someone a member with one tenant-wide role, without checks or e-mail (idempotent). For
     * onboarding and the local demo seed only; people are otherwise invited with {@link #invite}.
     */
    @Transactional
    public void addMember(UUID userId, String displayName, String roleCode) {
        if (users.findByUserId(userId).isEmpty()) {
            users.save(TenantUser.invite(userId, displayName, Instant.now()));
            audit.record("user.invited", "TenantUser", userId.toString(), Map.of("roles", List.of(roleCode), "system", true));
        }
        access.assign(userId, roleCode, null);
    }

    @Transactional
    public void markInviteSent(UUID userId) {
        TenantUser user = require(userId);
        user.inviteSent(Instant.now());
        users.save(user);
    }

    /** E-mail failure does not undo the invitation; the admin sees invite_sent_at empty and can resend. */
    private void sendSetupEmailBestEffort(UUID userId, Set<RequiredAction> actions) {
        try {
            identity.sendSetupEmail(userId, actions);
            markInviteSent(userId);
        } catch (IdentityProviderException e) {
            log.warn("Set-up e-mail for user {} not sent: {}", userId, e.getMessage());
        }
    }

    private TenantUser require(UUID userId) {
        return users.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("User"));
    }

    private UserView view(TenantUser user, @Nullable String email) {
        return new UserView(user.getUserId(), user.getDisplayName(), user.getStatus(), email, user.getInvitedAt(),
                user.getInviteSentAt(), user.getActivatedAt(), user.getDeactivatedAt(),
                roles.assignmentsOf(user.getUserId()), user.getVersion());
    }

    private static UserView withEmail(UserView view, @Nullable String email) {
        return new UserView(view.userId(), view.displayName(), view.status(), email, view.invitedAt(),
                view.inviteSentAt(), view.activatedAt(), view.deactivatedAt(), view.roles(), view.version());
    }
}
