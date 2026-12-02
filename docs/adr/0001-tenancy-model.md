# ADR-0001: Tenancy model — shared database with RLS, dedicated database option

- Status: Proposed
- Date: 2026-12-02

## Context

FurniStore is sold as SaaS to many small and mid-size furniture companies, and also installed
on a single client's intranet. Most tenants are small (one to a few branches, hundreds to a few
thousand SKUs). Some clients want their data physically separate. The cost per tenant must be low,
and a bug in one query must never leak data between tenants (OWASP API1: BOLA).

## Decision

1. One code base with a mode switch `app.tenancy.mode`:
   - `SHARED` (default SaaS): each service has one database; every tenant-owned table has
     `tenant_id uuid not null`.
   - `DEDICATED`: the database holds one tenant. Used for intranet installs and premium tenants.
     The schema, `tenant_id` column and RLS stay the same, so data can move between modes with a
     plain export/import.
2. **Two layers of isolation** in every mode:
   - Application: Hibernate 7 `@TenantId` on entities, value supplied by `TenantContext`.
   - Database: PostgreSQL Row-Level Security, `ENABLE` + `FORCE ROW LEVEL SECURITY` on every tenant
     table, policy `USING (tenant_id = current_setting('app.tenant_id', true)::uuid)` with the same
     `WITH CHECK`. Policies are created in Flyway migrations.
3. The application connects as role `<svc>_app`, which is **not** the table owner and has no
   `BYPASSRLS`. Flyway runs as `<svc>_migrator` (owner). Platform reporting jobs that must read
   across tenants use a separate, audited role.
4. The tenant is set per transaction with `SELECT set_config('app.tenant_id', ?, true)`
   (transaction-local), executed by a platform-commons hook at transaction start. This is safe
   with connection pools because the setting is cleared at commit/rollback.
5. `TenantContext` is filled **only** from the validated JWT (`organization` claim → `tenant_id`
   lookup). Never from a header, path or body. Background jobs and Kafka consumers set it from the
   event's `tenantid` attribute and the event is trusted only because it came from our outbox.
6. Branch scope (`X-Branch-Id`) is enforced in the application against the user's access snapshot.
   Branch is not part of RLS in Phase 1 (most queries are tenant-wide for admins).
7. Premium SaaS tenants on their own database (routing `DataSource` per tenant inside one
   deployment) are designed for but **not built in Phase 1**. Phase 1 `DEDICATED` = a separate
   installation.

## Consequences

- Cheapest model: one schema migration per service, not per tenant; one connection pool.
- A missing `tenant_id` filter in code returns no rows instead of other tenants' rows.
- Every tenant table needs an index leading with `tenant_id`, and unique constraints include it
  (`unique (tenant_id, sku)`).
- Noisy-neighbour risk in SHARED mode; mitigated with per-tenant rate limits, plan limits and
  per-tenant metrics. Large tenants can move to DEDICATED.
- Cross-tenant isolation tests are mandatory for every endpoint (Definition of Done).
- Tenant offboarding = delete by `tenant_id` in each service + object-storage prefix + Keycloak
  organization, driven by a `TenantDeleted` event.

## Alternatives considered

- **Schema per tenant**: good isolation, but migrations and connection pools grow with tenant count;
  poor fit for hundreds of small tenants.
- **Database per tenant for everyone**: strongest isolation, highest cost and ops load.
- **Discriminator column without RLS**: relies on every query being right; one bug leaks data.
