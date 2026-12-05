package com.furnistore.tenant.onboarding.application;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.tenant.branch.application.BranchService;
import com.furnistore.tenant.identity.application.IdentityProviderException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import com.furnistore.tenant.shared.application.TenantScopes;
import com.furnistore.tenant.shared.domain.TenantServiceErrorCode;
import com.furnistore.tenant.tenant.application.TenantAdministration;
import com.furnistore.tenant.tenant.application.TenantService;
import com.furnistore.tenant.tenant.domain.Country;
import com.furnistore.tenant.tenant.domain.TenantStatus;
import com.furnistore.tenant.user.application.MemberEnrolment;
import com.furnistore.tenant.user.application.MemberEnrolment.Enrolment;
import com.furnistore.tenant.user.application.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Onboards a store company (platform administrator only). A saga across the database and the
 * identity provider; every step is idempotent, so a request that failed half-way is resumed by
 * sending the same request again (same alias):
 * <ol>
 *   <li>tenant row, status PROVISIONING;</li>
 *   <li>{@code IDENTITY_ORGANIZATION}: Keycloak organization carrying the {@code tenant_id} attribute;</li>
 *   <li>{@code TENANT_SETUP}: settings from the country, first branch with its locations, built-in roles;</li>
 *   <li>{@code ADMIN_ACCOUNT}: the first administrator's account (created, or an existing one reused)
 *       and organization membership (new account) or a pending invitation (existing account);</li>
 *   <li>{@code ADMIN_MEMBERSHIP}: tenant member with the TENANT_ADMIN role for every branch;</li>
 *   <li>{@code ACTIVATION}: status ACTIVE, {@code TenantChanged(ONBOARDED)} published.</li>
 * </ol>
 * A failed step leaves the tenant FAILED with the step name. The set-up e-mail (new account) or the
 * invitation (existing account) goes out last and does not fail the onboarding; the platform
 * administrator can send it again.
 *
 * <p>Not transactional itself: each step runs its own transaction inside the new tenant's context.
 */
@Service
public class OnboardingService {

    private static final Logger log = LoggerFactory.getLogger(OnboardingService.class);

    private final TenantService tenants;
    private final TenantAdministration administration;
    private final OnboardingSetup setup;
    private final UserService users;
    private final IdentityProviderPort identity;
    private final MemberEnrolment enrolment;

    public OnboardingService(TenantService tenants, TenantAdministration administration, OnboardingSetup setup,
                             UserService users, IdentityProviderPort identity, MemberEnrolment enrolment) {
        this.tenants = tenants;
        this.administration = administration;
        this.setup = setup;
        this.users = users;
        this.identity = identity;
        this.enrolment = enrolment;
    }

    public record AdminUser(String email, String firstName, String lastName) {

        String displayName() {
            return (firstName + " " + lastName).trim();
        }
    }

    public record OnboardingCommand(String alias, String legalName, Country country, String planCode,
                                    BranchService.BranchCommand firstBranch, AdminUser admin) {
    }

    /**
     * @param setupEmailSent whether the set-up e-mail or the invitation went out; false if none was
     *                       needed (already a member with nothing to set up) or
     *                       it could not be sent (send it again with the admin-invite endpoint)
     */
    public record OnboardingResult(TenantService.TenantView tenant, UUID adminUserId, boolean setupEmailSent) {
    }

    public OnboardingResult onboard(OnboardingCommand command) {
        String stateCode = command.firstBranch().address().stateCode();
        if (command.country().requiresStateCode() && (stateCode == null || !stateCode.matches("^\\d{2}$"))) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                    "Branches in India need the two-digit GST state code");
        }
        UUID tenantId = startOrResume(command);
        String step = "IDENTITY_ORGANIZATION";
        try {
            String organizationId = identity.ensureOrganization(tenantId, command.alias(), command.legalName());
            TenantScopes.runIn(tenantId, () -> administration.linkOrganization(organizationId));

            step = "TENANT_SETUP";
            TenantScopes.runIn(tenantId, () -> setup.prepare(command.country(), command.firstBranch()));

            step = "ADMIN_ACCOUNT";
            Enrolment admin = ensureAdminAccount(organizationId, command.admin());

            step = "ADMIN_MEMBERSHIP";
            TenantScopes.runIn(tenantId, () -> users.addFirstAdmin(admin.userId(), command.admin().displayName()));

            step = "ACTIVATION";
            TenantScopes.runIn(tenantId, administration::activate);

            boolean sent = sendSetupEmail(tenantId, organizationId, admin);
            log.info("Tenant {} onboarded", tenantId);
            return new OnboardingResult(tenants.get(tenantId), admin.userId(), sent);
        } catch (RuntimeException e) {
            String failedStep = step;
            log.warn("Onboarding of tenant {} stopped at {}: {}", tenantId, failedStep, e.getMessage());
            try {
                TenantScopes.runIn(tenantId, () -> administration.markFailed(failedStep));
            } catch (RuntimeException markFailure) {
                e.addSuppressed(markFailure);
            }
            if (e instanceof DomainException domain && domain.errorCode().httpStatus() < 500) {
                throw domain; // a problem with the request itself: fix it and send it again
            }
            throw new DomainException(TenantServiceErrorCode.ONBOARDING_INCOMPLETE,
                    "Onboarding stopped at step " + failedStep + ". Send the same request again to resume.", e);
        }
    }

    /**
     * Invites an administrator to an active tenant: a replacement for one who left, or the first one
     * again when the set-up e-mail got lost. Idempotent.
     */
    public OnboardingResult inviteAdmin(UUID tenantId, AdminUser adminUser) {
        TenantService.TenantView tenant = tenants.get(tenantId);
        if (tenant.status() != TenantStatus.ACTIVE || tenant.idpOrganizationId() == null) {
            throw new DomainException(TenantServiceErrorCode.INVALID_TENANT_STATE, "The tenant is not active");
        }
        String organizationId = tenant.idpOrganizationId();
        Enrolment admin = ensureAdminAccount(organizationId, adminUser);
        TenantScopes.runIn(tenantId, () -> users.addFirstAdmin(admin.userId(), adminUser.displayName()));
        boolean sent = sendSetupEmail(tenantId, organizationId, admin);
        return new OnboardingResult(tenants.get(tenantId), admin.userId(), sent);
    }

    private UUID startOrResume(OnboardingCommand command) {
        Optional<TenantService.TenantView> existing = tenants.findByAlias(command.alias());
        if (existing.isEmpty()) {
            UUID tenantId = UuidV7.next();
            TenantScopes.runIn(tenantId, () -> administration.provision(command.alias(), command.legalName(),
                    command.country(), command.planCode()));
            return tenantId;
        }
        TenantService.TenantView tenant = existing.get();
        boolean resumable = tenant.status() == TenantStatus.PROVISIONING || tenant.status() == TenantStatus.FAILED;
        if (!resumable || tenant.country() != command.country() || !tenant.plan().code().equals(command.planCode())) {
            throw new DomainException(TenantServiceErrorCode.TENANT_ALIAS_TAKEN, "The alias " + command.alias() + " is taken");
        }
        TenantScopes.runIn(tenant.id(), administration::resumeProvisioning);
        return tenant.id();
    }

    /**
     * Administrators always need a second factor. A new account becomes a member and gets the set-up
     * e-mail; an existing account that can sign in keeps its password and gets an organization
     * invitation instead (see {@link MemberEnrolment}).
     */
    private Enrolment ensureAdminAccount(String organizationId, AdminUser admin) {
        IdentityProviderPort.IdentityUser account = enrolment.account(admin.email(), admin.firstName(),
                admin.lastName(), true);
        return enrolment.prepare(organizationId, account, true);
    }

    private boolean sendSetupEmail(UUID tenantId, String organizationId, Enrolment admin) {
        try {
            if (!enrolment.deliver(organizationId, admin)) {
                return false;
            }
            TenantScopes.runIn(tenantId, () -> users.markInviteSent(admin.userId()));
            return true;
        } catch (IdentityProviderException e) {
            log.warn("E-mail to the administrator of tenant {} not sent: {}", tenantId, e.getMessage());
            return false;
        }
    }
}
