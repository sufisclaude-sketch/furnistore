# Tenant domain — Phase 1 ERD

Status: **Built in Step 3** · Date: 2026-12-05 · Owner: `tenant-service` (`tenant_db`)

Covers the tenant register and plans (platform level), and per tenant: settings, branches and
warehouses, storage locations, feature flags, members, roles and branch-scoped role assignments.
Identity (e-mail, password, second factors, sessions) stays in Keycloak; see ADR-0002.

## Conventions

- `id uuid` primary key, UUIDv7 from the application; audit columns `created_at`, `created_by`,
  `updated_at`, `updated_by` and `version` (optimistic locking) on every table.
- **Platform tables** `plan` and `tenant` have no `tenant_id` and no RLS. They are reached only
  through platform endpoints (`platform:*` permissions) and, for the tenant's own row, by id from
  the token.
- **Every other table** has `tenant_id uuid not null`, RLS enabled and forced, and unique
  constraints leading with `tenant_id`.
- No cross-service foreign keys. Other services refer to `branch.id` and `location.id` by value and
  keep projections fed by `BranchChanged` / `LocationChanged` (from Step 4).

```mermaid
erDiagram
    plan ||--o{ tenant : "subscribed by"
    tenant ||--|| tenant_settings : "has"
    tenant ||--o{ branch : "has"
    branch ||--o{ location : "contains"
    tenant ||--o{ tenant_feature_flag : "switches"
    tenant ||--o{ tenant_user : "members"
    tenant ||--o{ tenant_role : "defines"
    tenant_role ||--o{ tenant_role_permission : "grants"
    tenant_role ||--o{ tenant_user_role : "assigned in"
    tenant_user ||--o{ tenant_user_role : "holds"
    branch |o--o{ tenant_user_role : "limits (null = all branches)"

    plan {
        uuid id PK
        text code UK "STARTER, GROWTH, ENTERPRISE"
        text name
        int max_branches "null = unlimited"
        int max_users "null = unlimited"
        int max_skus "enforced by catalog (Step 4)"
        boolean active
    }
    tenant {
        uuid id PK "= tenant_id everywhere"
        text alias UK "also the Keycloak organization alias"
        text legal_name
        char2 country "SA, IN; fixed"
        char3 currency "from country; fixed"
        uuid plan_id FK
        text status "PROVISIONING, FAILED, ACTIVE, SUSPENDED, CLOSED"
        text failed_step "onboarding step, when FAILED"
        text idp_organization_id "Keycloak organization id"
    }
    tenant_settings {
        uuid id PK
        uuid tenant_id UK
        text timezone "IANA"
        text default_locale "en, ar"
        text tax_registration_number "VAT no. or GSTIN"
        text invoice_prefix
        boolean allow_negative_stock
        numeric adjustment_approval_amount "numeric(19,4)"
        char3 adjustment_approval_currency "tenant currency"
        numeric discount_approval_percent "numeric(5,2)"
        text logo_object_key "upload in Step 8"
    }
    branch {
        uuid id PK
        uuid tenant_id
        text code "unique per tenant, fixed"
        text name
        text name_ar
        text type "STORE, WAREHOUSE"
        text timezone
        text address_line1
        text city
        text state_code "India: GST state code, required"
        boolean active "deactivated, never deleted"
    }
    location {
        uuid id PK
        uuid tenant_id
        uuid branch_id FK
        text code "unique per branch"
        text name
        text type "SHOWROOM, STOCKROOM, BIN, REPAIR, IN_TRANSIT"
        boolean active
    }
    tenant_feature_flag {
        uuid id PK
        uuid tenant_id
        text flag "unique per tenant, e.g. mobile-pos"
        boolean enabled
    }
    tenant_user {
        uuid id PK
        uuid tenant_id
        uuid user_id "Keycloak subject; unique per tenant"
        text display_name
        text status "INVITED, ACTIVE, DEACTIVATED"
        timestamptz invited_at
        timestamptz invite_sent_at
        timestamptz activated_at "first sign-in"
        timestamptz deactivated_at
    }
    tenant_role {
        uuid id PK
        uuid tenant_id
        text code "unique per tenant"
        text name
        boolean built_in "built-in roles are read-only"
    }
    tenant_role_permission {
        uuid id PK
        uuid tenant_id
        uuid role_id FK
        text permission "tenant permissions only"
    }
    tenant_user_role {
        uuid id PK
        uuid tenant_id
        uuid user_id
        uuid role_id FK
        uuid branch_id "null = every branch"
    }
```

## Rules

| Rule | Where |
|---|---|
| Branch and user counts stay within the plan (`PLAN_LIMIT_REACHED`), checked under a lock on the tenant row so concurrent requests cannot both take the last place; a downgrade below current usage is refused | `TenantService.reserveCapacityForOneMore`, `TenantAdministration.changePlan` |
| Deactivated users do not count against the plan; invited ones do | `UserUsage` |
| The last active branch cannot be deactivated | `BranchService.deactivate` |
| A new store gets a showroom and a stock room location, a warehouse a stock room | `BranchService.create` |
| Country and currency are fixed at onboarding; the approval threshold must be in the tenant's currency | `Tenant`, `SettingsService.update` |
| Built-in roles are read-only; a custom role in use cannot be deleted | `RoleService` |
| No privilege escalation: grant, change or remove only roles you could hold, in branches you cover | `RoleService` |
| `TENANT_ADMIN` applies to every branch; at least one remains | `RoleService` (`LAST_TENANT_ADMIN`) |
| A branch in a role assignment must be an active branch of the tenant; otherwise 422, whether it is inactive, unknown or another tenant's | `BranchService.requireActive` |
| Users cannot deactivate themselves; deactivation revokes all roles, withdraws a pending invitation and ends the Keycloak membership | `UserService.deactivate` |
| Branch-scoped callers see only members holding a role in one of their branches (others: 404) | `UserService` |
| An existing account that can sign in is invited to the organization and joins only by accepting; a new or unfinished account becomes a member and gets the set-up e-mail. `invite_sent_at` records either e-mail | `MemberEnrolment` |

## Onboarding saga

`POST /api/v1/platform/tenants` (platform administrator with MFA). Each step is idempotent; a
failed step leaves the tenant `FAILED` with `failed_step`; the same request again resumes.

1. `tenant` row, `PROVISIONING`.
2. `IDENTITY_ORGANIZATION`: Keycloak organization with attribute `tenant_id`.
3. `TENANT_SETUP`: settings from the country, first branch and its locations, built-in roles.
4. `ADMIN_ACCOUNT`: first administrator's account. A new account becomes a member of the
   organization; an existing one that can sign in is reused (keeps its password) and invited.
5. `ADMIN_MEMBERSHIP`: `tenant_user` and `TENANT_ADMIN` for every branch.
6. `ACTIVATION`: `ACTIVE`; `TenantChanged(ONBOARDED)`.
7. Set-up e-mail (set password, verify e-mail, enrol TOTP) for a new account, or the organization
   invitation for an existing one; failure does not undo onboarding,
   `POST /api/v1/platform/tenants/{id}/admin-invite` sends it again.
