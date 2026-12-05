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
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.application.UsageCounter;
import com.furnistore.tenant.user.application.MemberEnrolment.Delivery;
import com.furnistore.tenant.user.application.MemberEnrolment.Enrolment;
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
 * a failure never leaves someone with more access than intended: roles are revoked before the
 * membership is removed. How a person gets into the organization (invitation or set-up e-mail) is
 * decided by {@link MemberEnrolment}.
 *
 * <p><b>Visibility</b>: a caller with an all-branches role sees every member. A branch-scoped caller
 * sees only members holding a role in one of their branches; anyone else is "not found" to them.
 * Tenant-wide staff and deactivated members (who hold no roles) are therefore managed by
 * all-branches callers only.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final TenantUserRepository users;
    private final RoleService roles;
    private final AccessService access;
    private final TenantService tenants;
    private final IdentityProviderPort identity;
    private final MemberEnrolment enrolment;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public UserService(TenantUserRepository users, RoleService roles, AccessService access, TenantService tenants,
                       IdentityProviderPort identity, MemberEnrolment enrolment, AuditTrail audit,
                       PlatformTransactionManager transactionManager) {
        this.users = users;
        this.roles = roles;
        this.access = access;
        this.tenants = tenants;
        this.identity = identity;
        this.enrolment = enrolment;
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
        TenantContext caller = TenantContext.require();
        Page<TenantUser> page;
        if (caller.allBranches()) {
            page = status == null ? users.findAll(pageable) : users.findByStatus(status, pageable);
        } else {
            Set<UUID> visible = roles.userIdsInBranches(caller.branchIds());
            if (visible.isEmpty()) {
                page = Page.empty(pageable);
            } else {
                page = status == null ? users.findByUserIdIn(visible, pageable)
                        : users.findByUserIdInAndStatus(visible, status, pageable);
            }
        }
        return page.map(this::view);
    }

    public UserView get(UUID userId) {
        Objects.requireNonNull(tx.execute(status -> requireVisible(userId)));
        return load(userId);
    }

    /**
     * Invites someone by e-mail. A new account (or one that never finished set-up) becomes a member
     * and gets the set-up e-mail; an account that can already sign in (the person works for another
     * tenant) gets an organization invitation and joins by accepting it. Either way the person stays
     * {@code INVITED} until their first sign-in to this tenant.
     */
    public UserView invite(InviteCommand command) {
        tenants.checkCapacityForOneMore(UsageCounter.Resource.USERS);
        roles.checkAssignable(command.roles());
        boolean needsMfa = roles.grantsMfaPermission(command.roles());
        IdentityProviderPort.IdentityUser account = enrolment.account(command.email(), command.firstName(),
                command.lastName(), needsMfa);
        UUID userId = account.id();
        users.findByUserId(userId).ifPresent(existing -> {
            throw new DomainException(TenantServiceErrorCode.USER_ALREADY_MEMBER,
                    existing.getStatus() == TenantUserStatus.DEACTIVATED
                            ? "This person was deactivated; reactivate them instead"
                            : "This person is already a member");
        });
        String organizationId = tenants.organizationId();
        Enrolment prepared = enrolment.prepare(organizationId, account, needsMfa);

        String displayName = (command.firstName() + " " + command.lastName()).trim();
        try {
            tx.executeWithoutResult(status -> {
                tenants.reserveCapacityForOneMore(UsageCounter.Resource.USERS);
                users.save(TenantUser.invite(userId, displayName, Instant.now()));
                roles.replaceAssignments(userId, command.roles());
                audit.record("user.invited", "TenantUser", userId.toString(), Map.of(
                        "roles", command.roles().stream().map(RoleService.Assignment::roleCode).sorted().toList(),
                        "newAccount", prepared.newAccount(),
                        "delivery", prepared.delivery().name()));
            });
        } catch (RuntimeException e) {
            undoMembershipBestEffort(organizationId, prepared);
            throw e;
        }
        deliverBestEffort(organizationId, prepared);
        return load(userId);
    }

    /** Sends the invitation or the set-up e-mail again (fresh expiry; the previous link stops working). */
    public UserView resendInvite(UUID userId) {
        TenantUser user = Objects.requireNonNull(tx.execute(status -> requireVisible(userId)));
        if (user.getStatus() != TenantUserStatus.INVITED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Only invited users get a set-up e-mail");
        }
        String organizationId = tenants.organizationId();
        boolean needsMfa = roles.grantsMfaPermission(roles.assignmentsOf(userId));
        Enrolment prepared = enrolment.prepare(organizationId, userId, needsMfa);
        if (!enrolment.deliver(organizationId, prepared)) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE,
                    "Nothing to set up: the user can already sign in");
        }
        markInviteSent(userId);
        return load(userId);
    }

    /**
     * Ends the membership: roles are revoked (only roles the caller could grant), then a pending
     * invitation is withdrawn and the user removed from the tenant's organization, so they can no
     * longer sign in to it. The account stays; the person may work for other tenants. Repeating the
     * call finishes a half-done deactivation.
     */
    public UserView deactivate(UUID userId) {
        if (userId.equals(TenantContext.require().userId())) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "You cannot deactivate yourself");
        }
        tx.executeWithoutResult(status -> {
            TenantUser user = requireVisible(userId);
            if (user.getStatus() != TenantUserStatus.DEACTIVATED) {
                roles.revokeAll(userId, AccessChanged.Reason.USER_DEACTIVATED);
                user.deactivate(Instant.now());
                users.save(user);
                audit.record("user.deactivated", "TenantUser", userId.toString(), Map.of());
            }
        });
        String organizationId = tenants.organizationId();
        identity.cancelInvitation(organizationId, userId);
        identity.removeMember(organizationId, userId);
        return load(userId);
    }

    /**
     * Restores the membership without roles; assign roles again afterwards. Counts against the plan.
     * Someone who never signed in is invited again (invitation or set-up e-mail).
     */
    public UserView reactivate(UUID userId) {
        TenantUser user = Objects.requireNonNull(tx.execute(status -> requireVisible(userId)));
        if (user.getStatus() != TenantUserStatus.DEACTIVATED) {
            throw new DomainException(TenantServiceErrorCode.INVALID_USER_STATE, "Only deactivated users can be reactivated");
        }
        tenants.checkCapacityForOneMore(UsageCounter.Resource.USERS);
        String organizationId = tenants.organizationId();
        Enrolment prepared = null;
        if (user.getActivatedAt() != null) {
            identity.addMember(organizationId, userId);
        } else {
            prepared = enrolment.prepare(organizationId, userId, false);
        }
        tx.executeWithoutResult(status -> {
            tenants.reserveCapacityForOneMore(UsageCounter.Resource.USERS);
            TenantUser current = require(userId);
            current.reactivate();
            users.save(current);
            audit.record("user.reactivated", "TenantUser", userId.toString(), Map.of());
        });
        if (prepared != null) {
            deliverBestEffort(organizationId, prepared);
        }
        return load(userId);
    }

    @Transactional(readOnly = true)
    public List<RoleService.Assignment> rolesOf(UUID userId) {
        requireVisible(userId);
        return roles.assignmentsOf(userId);
    }

    @Transactional
    public List<RoleService.Assignment> replaceRoles(UUID userId, List<RoleService.Assignment> assignments) {
        TenantUser user = requireVisible(userId);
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
    private void deliverBestEffort(String organizationId, Enrolment prepared) {
        try {
            if (enrolment.deliver(organizationId, prepared)) {
                markInviteSent(prepared.userId());
            }
        } catch (IdentityProviderException e) {
            log.warn("Invitation of user {} not sent: {}", prepared.userId(), e.getMessage());
        }
    }

    /** The database refused the member (e.g. the plan limit was reached meanwhile): take the membership back. */
    private void undoMembershipBestEffort(String organizationId, Enrolment prepared) {
        if (prepared.delivery() == Delivery.INVITATION) {
            return; // nothing was granted yet
        }
        try {
            identity.removeMember(organizationId, prepared.userId());
        } catch (IdentityProviderException e) {
            log.warn("Membership of user {} not undone: {}", prepared.userId(), e.getMessage());
        }
    }

    private TenantUser require(UUID userId) {
        return users.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("User"));
    }

    /** The member, if the caller may see them (see the class comment); otherwise "not found". */
    private TenantUser requireVisible(UUID userId) {
        TenantUser user = require(userId);
        TenantContext caller = TenantContext.require();
        if (!caller.allBranches() && roles.assignmentsOf(userId).stream()
                .noneMatch(a -> a.branchId() != null && caller.branchIds().contains(a.branchId()))) {
            throw new ResourceNotFoundException("User");
        }
        return user;
    }

    /** The member with their e-mail (read from the identity provider, best effort), without a visibility check. */
    private UserView load(UUID userId) {
        UserView view = Objects.requireNonNull(tx.execute(status -> view(require(userId))));
        String email = null;
        try {
            email = identity.findUser(userId).map(IdentityProviderPort.IdentityUserProfile::email).orElse(null);
        } catch (IdentityProviderException e) {
            log.warn("E-mail of user {} not available: {}", userId, e.getMessage());
        }
        return new UserView(view.userId(), view.displayName(), view.status(), email, view.invitedAt(),
                view.inviteSentAt(), view.activatedAt(), view.deactivatedAt(), view.roles(), view.version());
    }

    private UserView view(TenantUser user) {
        return new UserView(user.getUserId(), user.getDisplayName(), user.getStatus(), null, user.getInvitedAt(),
                user.getInviteSentAt(), user.getActivatedAt(), user.getDeactivatedAt(),
                roles.assignmentsOf(user.getUserId()), user.getVersion());
    }
}
