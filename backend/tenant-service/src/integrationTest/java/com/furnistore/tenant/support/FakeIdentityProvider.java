package com.furnistore.tenant.support;

import com.furnistore.commons.core.id.UuidV7;
import com.furnistore.tenant.identity.application.IdentityProviderException;
import com.furnistore.tenant.identity.application.IdentityProviderPort;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory identity provider for integration tests: organizations, accounts, memberships,
 * invitations, second factors and sent set-up e-mails, plus injected failures. The real Keycloak adapter is tested
 * against Keycloak itself in {@code KeycloakIdentityProviderIT}. A component in the test source set, so
 * component scanning puts it in every tenant-service test context, ahead of the real adapter.
 */
@Component
@Primary
public class FakeIdentityProvider implements IdentityProviderPort {

    public record Account(UUID id, String email, String firstName, String lastName, Set<RequiredAction> requiredActions,
                          boolean emailVerified) {
    }

    public record SentEmail(UUID userId, Set<RequiredAction> actions) {
    }

    private final Map<UUID, String> organizations = new ConcurrentHashMap<>();
    private final Map<String, Account> accountsByEmail = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> members = new ConcurrentHashMap<>();
    private final Set<UUID> secondFactors = ConcurrentHashMap.newKeySet();
    private final List<SentEmail> emails = java.util.Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Integer> failures = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> invitations = new ConcurrentHashMap<>();
    private final List<UUID> invitationsSent = java.util.Collections.synchronizedList(new ArrayList<>());

    /** The next {@code times} calls of {@code method} fail as if the provider were down. */
    public void failNext(String method, int times) {
        failures.put(method, times);
    }

    /** An account that exists already (the person works for another tenant), with or without a second factor. */
    public UUID existingAccount(String email, boolean secondFactor) {
        Account account = new Account(UuidV7.next(), email, "Existing", "Person", EnumSet.noneOf(RequiredAction.class), true);
        accountsByEmail.put(email.toLowerCase(), account);
        if (secondFactor) {
            secondFactors.add(account.id());
        }
        return account.id();
    }

    public Optional<String> organizationOf(UUID tenantId) {
        return Optional.ofNullable(organizations.get(tenantId));
    }

    @Override
    public boolean isMember(String organizationId, UUID userId) {
        maybeFail("isMember");
        return members.getOrDefault(organizationId, Set.of()).contains(userId);
    }

    /** Invitation e-mails sent to the user (each send or resend counts). */
    public long invitationsSentTo(UUID userId) {
        synchronized (invitationsSent) {
            return invitationsSent.stream().filter(userId::equals).count();
        }
    }

    public boolean hasPendingInvitation(String organizationId, UUID userId) {
        return invitations.getOrDefault(organizationId, Set.of()).contains(userId);
    }

    /** The person follows the link in the invitation e-mail. */
    public void acceptInvitation(String organizationId, UUID userId) {
        if (!invitations.getOrDefault(organizationId, ConcurrentHashMap.newKeySet()).remove(userId)) {
            throw new IllegalStateException("No pending invitation");
        }
        members.computeIfAbsent(organizationId, id -> ConcurrentHashMap.newKeySet()).add(userId);
    }

    /** Marks a created account as set up (password set, e-mail verified), as after the set-up e-mail. */
    public void completeSetUp(UUID userId) {
        accountsByEmail.replaceAll((email, a) -> a.id().equals(userId)
                ? new Account(a.id(), a.email(), a.firstName(), a.lastName(), EnumSet.noneOf(RequiredAction.class), true)
                : a);
    }

    @Override
    public void inviteToOrganization(String organizationId, UUID userId) {
        maybeFail("inviteToOrganization");
        invitations.computeIfAbsent(organizationId, id -> ConcurrentHashMap.newKeySet()).add(userId);
        invitationsSent.add(userId);
    }

    @Override
    public void cancelInvitation(String organizationId, UUID userId) {
        maybeFail("cancelInvitation");
        invitations.computeIfPresent(organizationId, (id, invited) -> {
            invited.remove(userId);
            return invited;
        });
    }

    public Optional<Account> account(String email) {
        return Optional.ofNullable(accountsByEmail.get(email.toLowerCase()));
    }

    public List<SentEmail> emailsTo(UUID userId) {
        synchronized (emails) {
            return emails.stream().filter(email -> email.userId().equals(userId)).toList();
        }
    }

    @Override
    public String ensureOrganization(UUID tenantId, String alias, String name) {
        maybeFail("ensureOrganization");
        return organizations.computeIfAbsent(tenantId, id -> "org-" + UUID.randomUUID());
    }

    @Override
    public Optional<String> findOrganization(UUID tenantId) {
        maybeFail("findOrganization");
        return organizationOf(tenantId);
    }

    @Override
    public IdentityUser ensureUser(NewIdentityUser user) {
        maybeFail("ensureUser");
        Account existing = accountsByEmail.get(user.email().toLowerCase());
        if (existing != null) {
            return new IdentityUser(existing.id(), false);
        }
        Account created = new Account(UuidV7.next(), user.email(), user.firstName(), user.lastName(),
                EnumSet.copyOf(user.requiredActions()), false);
        accountsByEmail.put(user.email().toLowerCase(), created);
        return new IdentityUser(created.id(), true);
    }

    @Override
    public Optional<IdentityUserProfile> findUser(UUID userId) {
        maybeFail("findUser");
        return accountsByEmail.values().stream().filter(account -> account.id().equals(userId)).findFirst()
                .map(a -> new IdentityUserProfile(a.id(), a.email(), a.firstName(), a.lastName(), true, a.emailVerified()));
    }

    @Override
    public void addMember(String organizationId, UUID userId) {
        maybeFail("addMember");
        members.computeIfAbsent(organizationId, id -> ConcurrentHashMap.newKeySet()).add(userId);
    }

    @Override
    public void removeMember(String organizationId, UUID userId) {
        maybeFail("removeMember");
        members.getOrDefault(organizationId, ConcurrentHashMap.newKeySet()).remove(userId);
    }

    @Override
    public boolean hasSecondFactor(UUID userId) {
        maybeFail("hasSecondFactor");
        return secondFactors.contains(userId);
    }

    @Override
    public void requireActions(UUID userId, Set<RequiredAction> actions) {
        maybeFail("requireActions");
        accountsByEmail.values().stream().filter(account -> account.id().equals(userId))
                .forEach(account -> account.requiredActions().addAll(actions));
    }

    @Override
    public void sendSetupEmail(UUID userId, Set<RequiredAction> actions) {
        maybeFail("sendSetupEmail");
        emails.add(new SentEmail(userId, Set.copyOf(actions)));
    }

    private void maybeFail(String method) {
        boolean[] fail = {false};
        failures.computeIfPresent(method, (name, count) -> {
            fail[0] = true;
            return count > 1 ? count - 1 : null;
        });
        if (fail[0]) {
            throw new IdentityProviderException("Simulated failure of " + method, null);
        }
    }
}
