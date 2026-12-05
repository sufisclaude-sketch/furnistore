# ADR-0002: Identity provider — Keycloak behind standard OIDC

- Status: Proposed
- Date: 2026-12-02

## Context

We need login, MFA (TOTP and passkeys), password policy, brute-force protection, user invitations
and multi-tenant membership. The platform must run on AWS and on a client's intranet, and some
clients may later require their own SSO (Azure AD / Entra ID, ADFS, Google Workspace). Licence cost
should be zero for Phase 1.

## Decision

1. **Keycloak 26.8.x** (open source) is the identity provider in every deployment. One realm
   `furnistore`; **one Keycloak Organization per tenant**. Users may belong to several organizations;
   the organization is chosen at login and arrives in the token's `organization` claim.
2. Clients:
   - `furnistore-bff` — confidential client used by the gateway (Authorization Code + PKCE).
   - `furnistore-mobile` — public client (Authorization Code + PKCE, claimed HTTPS redirect).
   - `furnistore-swagger` — public client for Swagger UI "Authorize" (dev/staging only).
   - `tenant-service-admin` — service account with minimal Admin API roles (manage users and
     organizations in the realm, nothing else).
3. Tokens: access token 5 minutes; refresh token rotation with reuse detection (revoke refresh
   token, max reuse 0); SSO session at most 1 hour, 15 minutes idle (gateway session idle 15 min).
4. MFA: TOTP and WebAuthn/passkeys. Required for `PLATFORM_SUPER_ADMIN` and `TENANT_ADMIN`;
   optional (tenant setting) for others.
5. **Keycloak holds identity, not fine-grained authorization.** Tenant roles, role → permission
   mapping and branch scope live in tenant-service (see architecture §7.3). Tokens stay small.
6. Services depend only on standard OIDC/JWT (Spring Security OAuth2 Resource Server, issuer and
   JWKS). Keycloak-specific calls (Admin API) are confined to tenant-service behind an
   `IdentityProviderPort` interface so Keycloak can be swapped (Cognito, Entra ID) later.
7. Client SSO for intranet installs: Keycloak **identity brokering** (OIDC/SAML) to the client's
   IdP, mapped to the tenant's organization. No change in FurniStore code.
8. Keycloak runs on Kubernetes via the Keycloak Operator, with its own PostgreSQL database, 2+
   replicas, realm configuration as code (exported realm JSON for dev, a config tool such as
   keycloak-config-cli for environments).
9. Keycloak and the app must share one registrable domain (e.g. `auth.example.com` /
   `app.example.com`) so the BFF session cookie can be `SameSite=Strict`.
10. **Token contract** (Step 2): each organization carries a `tenant_id` attribute; the
    organization membership mapper adds the organization id and attributes to the token
    (`organization.<alias>.tenant_id`). An AMR mapper adds `amr`, and FurniStore's copies of the
    browser and direct-grant flows tag password as `pwd`, TOTP as `otp` and passkeys as `hwk`
    (valid for the 1-hour SSO session). Services grant administrative permissions only when `amr`
    shows a second factor, so MFA holds even if a Keycloak flow is misconfigured.
11. **Realm as code**: `infra/docker-compose/keycloak/realm-furnistore.json` holds Keycloak 26.8's
    default client scopes and flows (from a partial export of a fresh realm, ids, keys and secrets
    removed) plus FurniStore's settings. A Testcontainers contract test
    (`KeycloakTokenContractIT`) imports this exact file into Keycloak 26.8.2 and checks that a real
    token parses into the expected tenant, user and `amr`. Keycloak imports a realm only if it does
    not exist yet: after changing the file locally, delete the realm (or `./dev.ps1 reset`) and
    restart Keycloak.

12. **tenant-service service account** (Step 3): client `tenant-service-admin`, client
    credentials, `fullScopeAllowed: false`. Its service-account user holds exactly the
    realm-management roles `manage-realm` (create organizations), `manage-users`, `view-users`,
    `query-users` (Keycloak adds the read-only `query-groups` as part of `view-users`), mapped into
    the client's scope. Default client scopes `basic`, `roles` and **`kc-admin-api`**: Keycloak 26.8
    accepts Admin API calls only with the `…/admin/realms/<realm>` audience that scope adds; without
    it every call is 401 even with the right roles. The contract test checks roles, audience and a
    real Admin API call.
13. **Onboarding and invitations** go through `IdentityProviderPort` (Keycloak adapter, tested
    against Keycloak 26.8.2 and Mailpit): one organization per tenant with the `tenant_id`
    attribute (no e-mail domains) and `redirectUrl` = the gateway sign-in; accounts looked up by
    e-mail and reused across tenants (an existing account keeps its password). How a person gets
    in (`MemberEnrolment`, decided 2026-12-05):
    - **New account, or one that never finished set-up** (e-mail unverified): membership added
      directly, then `execute-actions-email` (set password, verify e-mail, enrol TOTP for
      administrative roles).
    - **Existing account that can sign in** (works for another tenant): a Keycloak **organization
      invitation** (`invite-existing-user`). The person becomes a member only by accepting it, so
      nobody joins a company without agreeing; a missing second factor is set as a required action
      and asked for at that sign-in. A second invite resends (Keycloak answers 409 to a duplicate);
      resending replaces the invitation and voids the old link; deactivation deletes it, which
      also voids the link.
    Links are valid 72 h (`execute-actions-email` lifespan, and the realm's
    `actionTokenGeneratedByAdminLifespan` for invitations) and return to the gateway sign-in.
    tenant-service copies no PII from Keycloak; it reads the e-mail on demand. Deactivation removes
    the membership but never deletes the account.

## Consequences

- **Risk accepted (Step 3; accepted by the product owner on 2026-12-05)**: `manage-realm` lets the
  service account change any realm setting, because Keycloak has no organization-only admin role. Mitigation: the secret exists only in
  tenant-service's environment, the client cannot log users in (no standard or direct grant), and
  every Admin API call sits behind `IdentityProviderPort`. Hardening later: Keycloak fine-grained
  admin permissions v2 to narrow the account to organizations and users.

- No licence cost; full control; same IdP on AWS and on-prem.
- We operate Keycloak ourselves: upgrades (security releases are frequent), backups, HA, theming
  (English + Arabic login pages).
- Organizations feature must be enabled on the realm; tests use the Keycloak Testcontainer with an
  imported realm.
- Keycloak upgrades must re-run the contract test; if default scopes or flows change, regenerate
  the defaults part of the realm file from a fresh export.

## Alternatives considered

- **Amazon Cognito**: managed, but weaker multi-organization support, AWS-only (breaks on-prem).
- **Auth0 / Okta / Entra ID External ID**: managed and strong, but per-user cost and not
  installable on an intranet.
- **Spring Authorization Server (self-built)**: full control, but we would build MFA, account
  management, brokering and admin UI ourselves.
