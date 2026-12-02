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
   token, max reuse 0); SSO session idle 30 min for admins, configurable per tenant plan.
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

## Consequences

- No licence cost; full control; same IdP on AWS and on-prem.
- We operate Keycloak ourselves: upgrades (security releases are frequent), backups, HA, theming
  (English + Arabic login pages).
- Organizations feature must be enabled on the realm; tests use the Keycloak Testcontainer with an
  imported realm.

## Alternatives considered

- **Amazon Cognito**: managed, but weaker multi-organization support, AWS-only (breaks on-prem).
- **Auth0 / Okta / Entra ID External ID**: managed and strong, but per-user cost and not
  installable on an intranet.
- **Spring Authorization Server (self-built)**: full control, but we would build MFA, account
  management, brokering and admin UI ourselves.
