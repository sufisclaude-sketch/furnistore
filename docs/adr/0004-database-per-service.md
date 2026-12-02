# ADR-0004: Database per service

- Status: Proposed
- Date: 2026-12-02

## Context

We split the backend into tenant, catalog, inventory and billing services so they can change,
deploy and scale on their own. A shared database with cross-service joins would couple them again
through the schema. At the same time, running many database servers is expensive for a young SaaS
and for small intranet installs.

## Decision

1. Each service owns **one logical PostgreSQL database** (`tenant_db`, `catalog_db`,
   `inventory_db`, `billing_db`), with its own roles (`<svc>_migrator`, `<svc>_app`). No service
   has credentials for another service's database.
2. Physical layout is a deployment choice:
   - **AWS**: one Aurora PostgreSQL 18 cluster per environment hosting all service databases in
     Phase 1; a service can move to its own cluster when load requires it, with no code change.
   - **Local dev**: one PostgreSQL container, one database per service.
   - **On-prem**: one PostgreSQL instance (operator-managed or client-provided), one database per service.
3. **No cross-service foreign keys or joins.** References to other services' entities are stored
   as plain UUIDs (`variant_id`, `location_id`, `branch_id`). Data from other services is obtained
   by API calls or kept as read-only **projections** fed by events (e.g. `product_variant_snapshot`
   in inventory).
4. Each service owns its Flyway migrations, run at deploy time by a Kubernetes Job (migrator role),
   not on application start in production.
5. Only standard PostgreSQL features plus `pgcrypto`. No Aurora-only features, so on-prem works.
6. Cross-service reports (dashboard) are built by aggregating per-service read endpoints in Phase 1.
   A reporting read store (fed by events) is a later decision.

## Consequences

- Services can evolve schemas independently; a bad migration affects one service.
- Business transactions across services use sagas (e.g. reservation → invoice → sale movement)
  instead of distributed transactions.
- Some data is duplicated in projections and is eventually consistent.
- Shared cluster in Phase 1 keeps cost down, but noisy services share I/O; monitor per-database
  metrics and split when needed.

## Alternatives considered

- **Shared database, schema per service**: cheaper still, but the temptation to join across
  schemas is high and grants are easy to get wrong.
- **One physical cluster per service from day one**: cleanest isolation, roughly 4x database cost.
- **Modular monolith with one database**: simplest to run; rejected because the brief asks for
  microservices. Each service is still a Spring Modulith app internally, so merging services later
  stays possible.
