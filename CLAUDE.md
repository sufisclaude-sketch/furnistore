# FurniStore — CLAUDE.md

Read this file first in every session. It carries the rules across sessions.

## Working rule

**Work one step at a time, and stop for review after each step.** At the end of every step, report:
what was built, how to run it, test results, and open questions. Then wait for "approved, next step"
or corrections. Do not start the next step on your own. Use plan mode for every new step.

## Project summary

FurniStore is a production-grade, multi-tenant SaaS platform for furniture stores (sofa sets,
cupboards, beds, dining sets, wardrobes). Each tenant is one store company with one or more
branches and warehouses. The same code must also install as a single-tenant deployment on a
client's intranet.

- **Deployment modes** (`app.tenancy.mode`):
  - `SHARED`: SaaS. One database per service, `tenant_id` on every row, PostgreSQL Row-Level Security.
  - `DEDICATED`: intranet/on-prem or premium tenant. Own database, same code, same RLS.
- **Country drives** currency, tax regime and e-invoicing. Saudi Arabia: SAR, 15% VAT, ZATCA
  (Fatoora). India: INR, GST (CGST+SGST / IGST, HSN), e-invoice IRN. Each new country is a plug-in.
- **Languages**: English and Arabic (RTL). All times stored in UTC.
- **Hosting**: **local development first** (Docker Compose on a developer machine). The AWS move
  (EKS, RDS/Aurora PostgreSQL, MSK, ElastiCache, S3) comes after local testing is done; region and
  data residency are decided then. Everything stays portable (containers, standard PostgreSQL,
  standard OIDC, S3 API, Redis protocol) so AWS and Kubernetes/OpenShift intranet installs work.
- **Item tracking**: both modes in Phase 1, set per variant: `SERIALIZED` (furniture; every unit
  has a serial + QR/barcode, internal serial and printable QR label when there is no barcode) and
  `QUANTITY` (accessories such as cushions; tracked by count per location).
- **Phase 1**: Inventory, product input (purchasing / GRN), billing / invoicing, admin and dashboard.
- **Phase 2** (later): sales operations and walk-in leads (`sales-service`). Phase 1 must not need rework for it.

Design docs: [docs/architecture.md](docs/architecture.md), [docs/adr/](docs/adr/),
[docs/domain/inventory-erd.md](docs/domain/inventory-erd.md), [docs/domain/tenant-erd.md](docs/domain/tenant-erd.md).

## Repo layout

```
furnistore/
├── CLAUDE.md
├── Makefile / dev.ps1       developer commands (same targets on Linux/macOS and Windows)
├── .env.example             local secrets template (`make env` / `./dev.ps1 env` creates .env)
├── backend/                 Gradle multi-project build (Kotlin DSL, Java 25, Spring Boot 4)
│   ├── settings.gradle.kts  project list; foojay toolchain resolver
│   ├── gradle/libs.versions.toml   version catalog — the ONLY place versions are declared
│   ├── build-logic/         convention plugins: furnistore.java-, library-, spring-boot-conventions
│   ├── platform-commons/    shared libraries:
│   │     commons-core       Money, error codes, DomainException
│   │     commons-web        RFC 9457 problems, OpenAPI conventions
│   │     commons-security   JWT resource server, TenantContext, permissions, MFA policy, authz
│   │     commons-data       RLS connection hook, TenantScopedEntity, PlatformEntity, audit log, platform migrations
│   │     commons-messaging  outbox (event_publication) to Kafka, CloudEvents headers, IntegrationEvent,
│   │                        inbox (processed_event) and IntegrationEventConsumer
│   │     commons-storage    ObjectStoragePort (S3 API), UploadInspector (magic bytes), MalwareScanner hook
│   │     commons-test       PostgreSQL with real roles, Kafka, TestIdentityServer, ArchUnit rules, smoke tests
│   ├── api-gateway/         edge + BFF for the web app
│   ├── tenant-service/
│   ├── catalog-service/
│   ├── inventory-service/
│   └── billing-service/
├── web/                     React 19 + TypeScript + Vite + MUI (admin web app)
├── mobile/                  Flutter staff app (phones + tablet POS)
├── design/                  design tokens exported from Figma, design notes
├── docs/
│   ├── architecture.md
│   ├── adr/                 architecture decision records
│   ├── domain/              ERDs and domain notes
│   └── openapi/furnistore.yaml   merged OpenAPI 3.1 spec (source of truth for web + mobile clients)
└── infra/
    ├── docker-compose/      local stack
    ├── helm/                charts for all services (EKS and OpenShift) — later
    └── terraform/           AWS infrastructure — later, after local testing
```

## Confirmed decisions (2026-12-02)

| Topic | Decision |
|---|---|
| Build tool | **Gradle** (Kotlin DSL, version catalog, convention plugins) instead of Maven — see [ADR-0010](docs/adr/0010-gradle-build.md) |
| Spring Boot line | 4.2.0 + Spring Cloud 2026.0.0 |
| PostgreSQL | 18 |
| Cache / sessions / rate limits | **Redis** (not Valkey) |
| Object storage | **MinIO** locally and on-prem (S3 API; Amazon S3 on AWS) — see [ADR-0009](docs/adr/0009-redis-and-minio.md) |
| Messaging on small intranet installs | **Kafka only** (single KRaft broker minimum); no RabbitMQ variant |
| `DEDICATED` mode in Phase 1 | separate installation only |
| Item tracking | `SERIALIZED` and `QUANTITY` both in Phase 1 |
| Authorization | identity in Keycloak; roles, permissions, branch scope in tenant-service |
| Configuration | Kubernetes ConfigMaps/Secrets (env vars locally); no Spring Cloud Config Server |
| Environment | local Docker Compose now; AWS region and residency decided before the AWS move |
| Other ERDs (catalog, billing, tenant) | drawn at their own steps |
| E-invoicing | interfaces + stubs in Phase 1; live ZATCA / IRP later |
| Web logout (2026-12-04) | The web app logs out with a **full-page form POST** to `/logout` (with the CSRF token), never XHR/fetch, so the redirect also ends the Keycloak SSO session |
| Sign-in session and MFA lifetime (2026-12-04) | A sign-in session lasts **at most 1 hour and ends after 15 minutes idle** (Keycloak SSO session and gateway session). MFA proof lasts the whole session; no step-up re-authentication for admin actions for now |
| Role-change delay (2026-12-04, updated 2026-12-05) | Permission changes apply **within seconds** (`AccessChanged` events evict every service's access-snapshot cache); **60 s worst case** if Kafka is late (cache expiry) |
| Who sees which members (2026-12-05) | Callers whose roles cover every branch see all members; **branch-scoped callers see only members holding a role in one of their branches** (others are 404 on every `/api/v1/users` endpoint) |
| Adding someone who already has an account (2026-12-05) | They get a **Keycloak organization invitation** and join only by accepting it (consent); new or unfinished accounts are added directly and get the set-up e-mail. Links valid 72 h |
| Plan limits under concurrency (2026-12-05) | Adding a branch or user **locks the tenant row** before counting, so concurrent requests cannot both take the last place |
| Foreign or inactive branch in a role assignment (2026-12-05) | **422** `BUSINESS_RULE_VIOLATION`, the same for unknown, inactive and another tenant's branch (reveals nothing) |
| tenant-service `manage-realm` (2026-12-05) | Risk **accepted** (ADR-0002): Keycloak has no organization-only admin role; narrow with fine-grained admin permissions later |
| Price lists (2026-12-05) | **Tenant-wide** price lists; exactly one is the default (tills use it). Branch price lists later |
| Product attributes (2026-12-05) | **Defined by the tenant and attached to categories**; subcategories inherit them. Level `PRODUCT` (attribute) or `VARIANT` (option such as fabric or colour) |
| Cost price visibility (2026-12-05) | `cost` is returned only to callers with `price:manage` or `finance:read`; never in events |
| State topics (2026-12-06) | Tenant, settings, branch, location, product, variant and price topics are **compacted** (latest state per key kept forever); `access` keeps the delete policy |
| Tracking mode lock (2026-12-06) | A variant's tracking mode can change until its first stock movement; inventory sets `tracking_mode_locked` (Step 5) |
| Swagger UI sign-in (2026-12-07) | The gateway's Swagger UI signs in through the **gateway session** (bar with Sign in / Sign out; no token in the browser); "Authorize" stays for popup-capable browsers |
| Permission lookup timeout (2026-12-07) | Services wait up to **5 s** for tenant-service's `/api/v1/me` (connect 2 s), enough for the first call after a restart |
| Arabic search normalisation (2026-12-07) | Letter normalisation (أ/ا/إ, ة/ه) comes **later, with OpenSearch**; PostgreSQL search stays as is |

## Tech stack and pinned versions

Verified on **2026-12-02** against Maven Central, the Gradle Plugin Portal, services.gradle.org,
Docker Hub, Quay, Adoptium and AWS docs. All backend versions live in
`backend/gradle/libs.versions.toml`. Prefer versions managed by the imported BOMs (Spring Boot,
Spring Cloud, Spring Modulith, springdoc); give a library its own version only when no BOM manages
it, and override a BOM-managed version only with a comment explaining why.

### Build

| Component | Pinned | Notes |
|---|---|---|
| Gradle | **9.9.3** (wrapper, SHA-256 verified) | Runs on any JDK 17+; compiles with the JDK 25 toolchain (auto-downloaded by the foojay resolver if missing). |
| Spring dependency-management plugin | **1.1.7** | Imports the BOMs into every configuration. |
| JaCoCo | **0.8.16** | Coverage gate in `check`. |
| CycloneDX Gradle plugin | **3.6.1** | `./gradlew cyclonedxBom` → `backend/build/reports/cyclonedx/bom.json`. |
| OWASP Dependency-Check Gradle plugin | **13.0.0** | `./gradlew --no-configuration-cache --no-parallel dependencyCheckAggregate`; fails on CVSS ≥ 7. Requires `NVD_API_KEY` in the environment (GitHub secret in CI; your terminal locally, never `.env`). |

### Backend

| Component | Pinned | Notes |
|---|---|---|
| Java | **25 LTS** (Eclipse Temurin 25.0.5.1+2) | Virtual threads on (`spring.threads.virtual.enabled=true`). |
| Spring Boot | **4.2.0** (GA 2026-11-19) | Spring Framework 7. Supersedes 4.1.x, which the prompt doc named as current. |
| Spring Cloud | **2026.0.0 "Paddington"** | The train for Boot 4.2. Oakwood (2025.1.x) is for Boot 4.0/4.1 only. |
| Spring Modulith | **2.2.0** | Module boundaries inside each service + event publication registry (outbox). |
| Hibernate ORM | 7.4.15.Final (Boot-managed) | Do not take Hibernate 8 (CR only). |
| Jackson | 3.1.8 (Boot-managed) | Jackson 3: packages are `tools.jackson.*`. |
| Flyway | 12.11.0 (Boot-managed) | 13.x exists; stay on Boot-managed unless a fix is needed. |
| PostgreSQL JDBC | 42.7.14 (Boot-managed) | |
| springdoc-openapi | **3.2.1** | Built against Boot 4.2.0. OpenAPI 3.1. |
| MapStruct | **1.6.3** | 1.7 is beta only. |
| Bucket4j | **8.23.0** (`bucket4j_jdk17-core` + Lettuce integration) | Rate limiting. |
| Kafka clients | 4.4.0 (Boot-managed) | |
| Lettuce | 7.8.0 (Boot-managed) | Redis client. |
| Micrometer | 1.18.0 (Boot-managed) | + OpenTelemetry (OTLP) for traces. |
| JUnit Jupiter | 6.1.3 (Boot-managed) | Boot 4 moved to JUnit 6 (same Jupiter API). |
| Testcontainers | **2.0.5** | Postgres (with migrator/app roles), Redis, Keycloak (generic container importing the real realm file), later Kafka and MinIO. Integration-test suites run one project at a time (`TestcontainersLimit` build service). |
| ArchUnit | **1.5.1** | |
| REST Assured | **7.0.0** | Verify Groovy compatibility at Step 1. |
| Pact JVM | **4.7.7** | Consumer-driven contracts between services. |
| AWS SDK for Java v2 | **2.60.0** (BOM) | `s3` + `apache5-client`: object storage for MinIO and Amazon S3 (commons-storage). |

### Runtime services (images)

| Component | Local / on-prem image | AWS managed | Notes |
|---|---|---|---|
| PostgreSQL | **18.7** | RDS / Aurora PostgreSQL 18.7 | 18 has native `uuidv7()`. 19.0 is out but not on RDS yet. |
| Keycloak | **26.8.2** (`quay.io/keycloak/keycloak`) | Keycloak on EKS (Operator) | 26.8.2 includes a security fix over 26.7.x. |
| Kafka (KRaft) | **4.2.2** (`apache/kafka`) | Amazon MSK 4.2.x | Broker version matches the newest MSK line. No ZooKeeper. |
| Redis | **8.12.0** (`redis`, GA 2026-11-22) | ElastiCache (Redis OSS 7.2 or Valkey) — decided at the AWS move | Use only commands available in Redis OSS 7.2 (no Redis 8 query engine, JSON or vector types) so the AWS move is a config change. |
| MinIO | **`cgr.dev/chainguard/minio`**, pinned by digest | Amazon S3 | Official `minio/minio` images are no longer published (Docker Hub 404) and the upstream repo is archived. Chainguard rebuilds from source daily. See [ADR-0009](docs/adr/0009-redis-and-minio.md). |
| Observability | **`grafana/otel-lgtm:0.41.2`** (Grafana, Prometheus, Tempo, Loki, OTel Collector in one dev container) | Separate components on EKS (or AWS managed Prometheus/Grafana) | Services export traces and metrics over OTLP (`:4318`). |
| Mail (dev only) | **`axllent/mailpit:v1.34.1`**, pinned by digest | Real SMTP relay (e.g. Amazon SES), decided at the AWS move | Catches every e-mail Keycloak sends (invitations): UI http://localhost:8025, SMTP 1025. |

### Web and mobile (pinned at their own Step 1)

- Web: React 19 + TypeScript (strict), Vite, pnpm, MUI v9 + MUI X, TanStack Query, React Router,
  React Hook Form + Zod, Zustand, i18next, Orval-generated client.
- Mobile: Flutter 3.50 / Dart 3, Riverpod, go_router, Dio + generated client, freezed, Drift,
  flutter_appauth, flutter_secure_storage, mobile_scanner, local_auth.

### Delivery

Docker (distroless, non-root images from the Boot jars; Jib vs. `bootBuildImage` decided at Step 8),
Helm, Terraform, GitHub Actions ([.github/workflows/backend-ci.yml](.github/workflows/backend-ci.yml)).

CI runs on pushes to `main` and `dev`, on pull requests and nightly. Repository settings it uses:
secret `NVD_API_KEY` (Dependency-Check), and variable `CODE_SCANNING_ENABLED` — set it to `true` only
when GitHub code scanning is available (public repo, or private repo with GitHub Code Security); it
turns on the CodeQL job and the SARIF upload. While the repo is private without Code Security, both
are skipped and Semgrep is the static-analysis gate. The repo is private; work happens on `dev`.

## Build and run

Windows: `./dev.ps1 <target>`. Linux/macOS: `make <target>`. Same targets:

| Target | What it does |
|---|---|
| `env` | Create `.env` from `.env.example` with random local secrets (never overwrites) |
| `up` / `down` / `reset` | Start / stop / stop and delete volumes of the local stack |
| `test` | Unit tests (`src/test`, no Docker) |
| `check` | Unit + integration tests (`src/integrationTest`, `*IT`, Testcontainers) + coverage gate |
| `run <svc>` | Run one service against the local stack (`local` profile is the default) |
| `sbom` | CycloneDX SBOM |
| `depcheck` | OWASP Dependency-Check of shipped code (uses `NVD_API_KEY`; `dev.ps1` asks for it if unset, for that run only) |

Directly: `cd backend && ./gradlew check`. Test layout: unit tests in `src/test/java`,
Testcontainers tests in `src/integrationTest/java` named `*IT`; shared test support (pinned images,
`AbstractServiceSmokeIT`) in `platform-commons/commons-test`.

### Signing in locally

1. `./dev.ps1 up`, then `./dev.ps1 run tenant-service` and `./dev.ps1 run api-gateway`.
2. Open http://localhost:8080/oauth2/authorization/keycloak and sign in as `demo.manager` (password:
   `KC_DEV_DEMO_PASSWORD` in `.env`). You land on `/api/v1/me`: the demo tenant, the Store manager
   role and its permissions. `platform.admin` must enrol TOTP on first login.
3. Swagger UI: http://localhost:8080/swagger-ui.html. **Sign in** in the bar at the top (gateway
   session, a full-page redirect to Keycloak and back; works in every browser, including the
   Claude app's browser pane) and **Sign out** there to switch users. "Authorize" (client
   `furnistore-swagger`, scopes `openid organization`) still works in browsers that open its popup.

In the Claude desktop app, `.claude/launch.json` starts tenant-service, catalog-service and
api-gateway from the browser pane (fixed ports 8081, 8082, 8080).

The realm file is imported only when the realm does not exist. After changing
`infra/docker-compose/keycloak/realm-furnistore.json`, delete the `furnistore` realm (admin console)
or run `./dev.ps1 reset` (deletes all local data), then start Keycloak again. In the `local` profile
tenant-service seeds the demo tenant `demo-furniture` (SA, GROWTH, "Riyadh Showroom" + "Riyadh
Warehouse", built-in roles, `demo.manager` as Store manager) through the same services onboarding
uses (`DemoTenantSeeder`).

### Onboarding a tenant locally

1. Sign in to Swagger UI as `platform.admin` (enrol TOTP on first login; administrative calls need it).
2. `POST /api/v1/platform/tenants` with alias, legal name, country (`SA`/`IN`; India needs the
   branch's two-digit GST `stateCode`), plan (`STARTER`/`GROWTH`/`ENTERPRISE`), first branch and
   administrator e-mail. A failed step leaves the tenant `FAILED`: send the same request again.
3. Open Mailpit (http://localhost:8025): a new administrator's e-mail links to Keycloak to set a
   password, verify the e-mail and enrol TOTP, then returns to the gateway sign-in. Someone who
   already has an account gets "Invitation to join the … organization" instead and joins by
   following the link. `POST /api/v1/platform/tenants/{id}/admin-invite` sends it again or adds
   another administrator.
4. The administrator invites staff with `POST /api/v1/users` (same e-mails as above) and assigns
   roles per branch with `PUT /api/v1/users/{id}/roles`.

### Trying the catalog locally

1. `./dev.ps1 env` adds keys that are missing from an existing `.env` (the MinIO `catalog-service`
   user) without changing the others. Then `./dev.ps1 up`.
2. Run `tenant-service`, `catalog-service` (port 8082) and `api-gateway`. catalog-service reads
   `furnistore.tenant.tenant.v1` from the start, so it learns the demo tenant and creates its
   default price list `RETAIL`; until then catalog writes answer 503 `TENANT_NOT_READY`.
3. In Swagger UI as `demo.manager` (choose the `catalog` definition at the top):
   - `POST /api/v1/attributes` (e.g. `fabric`, `ENUM`, level `VARIANT`), `POST /api/v1/categories`
     (Living Room, then Sofas under it), `PUT /api/v1/categories/{id}/attributes`, `POST /api/v1/brands`;
   - `POST /api/v1/products`, `POST /api/v1/products/{id}/variants`, `POST /api/v1/products/{id}/activate`;
   - `PUT /api/v1/price-lists/{id}/prices`, `POST /api/v1/variants/{id}/barcodes` with
     `{"type": "INTERNAL"}`, then `GET /api/v1/barcodes/{value}` and `GET /api/v1/variants?q=…`;
   - `POST /api/v1/products/{id}/images` (multipart, JPEG/PNG/WebP up to 5 MB) and open the `url`.

## Coding conventions

### General
- Java 25 language level. Use records for DTOs, commands, events and value objects.
- No Lombok. No field injection (constructor injection only). No `@Autowired` on fields.
- Each service is a Spring Modulith application. Package layout per module:
  `com.furnistore.<service>.<module>.{api, application, domain, infrastructure}`.
  `domain` has no Spring or JPA web dependencies beyond JPA annotations on entities. ArchUnit enforces this.
- Never expose JPA entities over the API. Map with MapStruct. No mass assignment.
- Money is always `Money(BigDecimal amount, CurrencyUnit currency)` in Java and `numeric(19,4)` +
  `char(3)` currency in SQL. Never `double`/`float`. See [ADR-0006](docs/adr/0006-money-handling.md).
- Time: `Instant` in code, `timestamptz` in SQL, ISO-8601 UTC on the wire. Branch time zone only for display and "business day" logic.
- IDs: UUIDv7, generated in the application. Never expose sequential IDs.
- Optimistic locking (`@Version`) on every aggregate root.
- Null handling: `Optional` only as a return type; validate inputs with Jakarta Validation.

### API
- REST, `/api/v1/...`, OpenAPI 3.1 from springdoc. See [ADR-0005](docs/adr/0005-api-versioning.md).
- Errors are RFC 9457 `application/problem+json` with a stable `code` field. No stack traces.
- `Idempotency-Key` header required on POST for invoices, payments, GRNs and stock adjustments.
- `X-Branch-Id` header is validated against the caller's branch scope. Tenant comes only from the token.
- Money on the wire: `{"amount": "1234.5000", "currency": "SAR"}` (amount as string).
- Pagination: `page`, `size` (max 200), `sort`; cursor pagination for ledgers and audit logs.
- Every controller and DTO annotated (`@Tag`, `@Operation`, `@ApiResponse`, `@Schema` with
  realistic furniture examples). Request examples must be accepted as they are by "Try it out"
  (catalog-service's `ApiExamplesIT` sends them).

### Data
- One database per service (one schema per service locally). No cross-service joins or foreign keys.
- Flyway per service: `V<n>__<snake_case_description>.sql`; RLS policies live in Flyway.
- Every tenant table has `tenant_id uuid not null`, RLS enabled and forced, and an index leading with `tenant_id`.
- Audit columns on every table: `created_at`, `created_by`, `updated_at`, `updated_by`, `version`.
- Ledger tables (stock movements, audit log, invoice numbers) are append-only. Corrections are new rows.

### Messaging
- Domain events go through the outbox (Spring Modulith event publication registry) and are externalized to Kafka.
  Add `commons-messaging`, make the event a record implementing `IntegrationEvent`, and publish it
  with `ApplicationEventPublisher` inside the transaction; routing, key and headers are automatic.
  One event per aggregate with a `change` field (`BranchChanged`), declared in `<module>.api.event`.
- Topic name: `furnistore.<service>.<aggregate>.v<major>`; key = `<tenantId>:<aggregateId>`. Each
  producing service declares its topics as `NewTopic` beans (created only if missing; if Kafka was
  not ready at start-up, `TopicProvisioner` retries every 30 s).
- Envelope: CloudEvents 1.0 binary mode (`ce_*` headers incl. `ce_tenantid`; body = the event as
  JSON).
- State topics are compacted: declare them with `MessagingProperties.compactedTopic(name)`; others with
  `topic(name)`.
- **Consumers**: implement `IntegrationEventConsumer` (`name()`, `topics()`, `handle(body, metadata)`)
  as a bean. Group `<service>.<name>`; the handler runs as `TenantContext.system` for the event's
  tenant, in one transaction with its `processed_event` row (duplicates skipped); retries, then
  `<topic>.<group>.dlt`. Ignore events older than the state you hold (compare `occurredAt`).
- Topics so far: `furnistore.tenant.{tenant,settings,branch,location,access}.v1`,
  `furnistore.catalog.{product,variant,price}.v1`. Every service listens to `access` and `tenant`
  to evict cached access snapshots (commons-security); catalog-service projects `tenant`
  (`catalog_tenant`: currency, country, SKU limit).

### Tenancy and security building blocks (use these, do not re-invent)
- **Entity**: extend `TenantScopedEntity` (commons-data). Never set `tenantId` yourself.
- **Migration** for every tenant table, in the same file as `create table`:
  ```sql
  alter table <t> enable row level security;
  alter table <t> force row level security;
  create policy <t>_tenant_isolation on <t>
      using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
      with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
  ```
  The smoke test fails the build if a table with `tenant_id` misses this.
- **Authorization**: `@PreAuthorize("@authz.can('<permission>')")` or
  `@authz.canInBranch('<permission>', #branchId)`. New permissions go into `Permissions` and, if
  appropriate, `BuiltInRole`. Administrative ones go into `Permissions.REQUIRES_MFA`.
- **Current caller**: `TenantContext.require()` (tenant, user, branch). Background work:
  `TenantContext.runAs(context, task)`; event consumers and jobs act as `TenantContext.system(tenantId,
  service)` (no permissions, audited as `SYSTEM`).
- **Audit**: entity changes are audited automatically; mark PII fields `@AuditMasked`; record business
  actions with `AuditTrail.record(action, type, id, details)` inside the transaction;
  `@AuditExcluded` only for append-only ledger rows.
- **Platform tables** shared by all services go in `commons-data/src/main/resources/db/platform`
  (own history `flyway_platform_history`: V1 `audit_log`; commons-messaging adds V2
  `event_publication` and V3 `processed_event`), never in a
  service's `db/migration`. Global (non-tenant) tables of one service, like tenant-service's `plan`
  and `tenant`, extend `PlatformEntity` and are reachable only through platform endpoints.
- **Acting inside a tenant for a platform administrator**: `TenantScopes.callIn(tenantId, ...)`
  around a call to a `@Transactional` bean method (Hibernate takes the tenant when the session opens).
- **Inactive tenants**: every service refuses a tenant that is not `ACTIVE` with 403
  `TENANT_INACTIVE` (status comes with the access snapshot); nothing to do per endpoint.
- **Tests**: integration tests use `FurniStorePostgres.register` (app role, RLS active),
  `FurniStoreKafka.register` (Kafka 4.2) and `TestIdentityServer` (signed tokens with any tenant,
  roles, `amr`; `grant(...)` stubs `/api/v1/me`, `tenantStatus(...)` suspends a tenant).
  tenant-service tests extend `AbstractTenantServiceIT` (fake identity provider; the Keycloak
  adapter is tested against real Keycloak + Mailpit). catalog-service tests extend
  `AbstractCatalogServiceIT` (Kafka, MinIO via `FurniStoreMinio.register`; `tenant(...)` publishes a
  `TenantChanged` and waits for the projection). Every tenant-scoped endpoint gets a two-tenant
  isolation test.

### Logging and observability
- Structured JSON logs. Every log line and span carries `tenantId`, `userId`, `traceId`.
- Never log tokens, passwords, PII (phone, email, national IDs) or full card data.

### Testing
- Unit tests for domain logic; Testcontainers integration tests for persistence, messaging and security.
- Every service has cross-tenant isolation tests (tenant A can never read or write tenant B data).
- ArchUnit tests for layering and module boundaries. Pact tests for service-to-service contracts.
- Test names describe behaviour: `shouldRejectAdjustment_whenNegativeStockNotAllowed`.

### Git
- Trunk-based: short-lived branches, PRs into `main`, Conventional Commits (`feat(inventory): ...`).
- No secrets in Git. Gitleaks runs in CI and as a pre-commit hook.

## Security rules (non-negotiable)

Mapped to OWASP ASVS 5 and OWASP API Security Top 10 (2023).

1. **Tenant isolation (BOLA)**: tenant comes from the JWT only, never from a client header or body.
   Every query is filtered by tenant through RLS (`app.tenant_id`, set on each connection Hibernate
   acquires and cleared on release, see ADR-0001) and by branch scope in the application. The app DB user is not the table owner, and RLS is `FORCE`d. Integration tests
   prove tenant A cannot read or write tenant B data.
2. **Authentication**: Keycloak (OIDC). Access tokens 5 minutes. Refresh-token rotation with reuse
   detection. PKCE for public clients. MFA (TOTP + WebAuthn/passkeys) enforced for admin roles.
   Brute-force protection and password policy on.
3. **No tokens in browser storage.** The web app uses the gateway BFF with an httpOnly, Secure,
   SameSite=Strict session cookie and CSRF protection on mutations.
4. **Authorization**: permission-based (`product:create`, `stock:adjust`, `invoice:void`,
   `discount:approve`), never role-name checks in code. Every check is tenant + branch scoped.
5. **Input**: DTOs only, Bean Validation on all inputs, parameterized queries only, file upload
   type/size checks (magic bytes, not extension) and an antivirus scan hook.
6. **Business logic**: optimistic locking on stock and invoices, idempotency keys on POST invoice /
   payment / GRN, no negative stock unless the tenant setting allows it, approval workflow for large
   adjustments and discounts, gapless invoice numbers per tenant + branch.
7. **Transport and headers**: TLS everywhere, HSTS, CSP, `X-Content-Type-Options: nosniff`,
   `frame-ancestors 'none'`. Actuator only on the management port, never through the gateway.
8. **Data**: PII columns (customer phone/email) encrypted with AES-GCM through a JPA converter (key
   from KMS/Vault). Secrets from AWS Secrets Manager (Vault or Kubernetes Secrets on-prem), never in
   Git or images. Audit log is append-only.
9. **Rate limiting** per tenant and per user at the gateway (Bucket4j + Redis).
10. **Errors**: generic messages, no stack traces, no internal IDs of other tenants.
11. **Supply chain**: OWASP Dependency-Check, Trivy image scan, Semgrep/CodeQL, Gitleaks, CycloneDX
    SBOM in CI. Distroless, non-root images. Pin images by digest in Helm values.
12. **API docs**: Swagger UI on in dev and staging. In prod off, or only for `PLATFORM_SUPER_ADMIN`
    behind an IP allowlist. `/v3/api-docs` is never public in prod.
13. **Claude Code safety**: dev database users only (no production access), never paste real
    secrets into prompts, MCP connectors scoped to this repo in `.mcp.json`.

## Accepted findings (supply chain)

Scans cover what ships. A finding is accepted only with a reason, a scope and a review date; re-check
each one when the named library releases an update, and remove it here when fixed.

| Since | Finding | Where | Why accepted | Re-check |
|---|---|---|---|---|
| 2026-12-03 | CVE-2026-71290, CVE-2026-54399, CVE-2026-54428 (High/Critical) in httpclient5 5.5.1 / httpcore5 5.3.6 shaded inside `docker-java-transport-zerodep` 3.7.1 | `platform-commons/commons-test` only (Testcontainers 2.0.5) — test tooling, never on a service or gateway runtime classpath; excluded from Dependency-Check via `skipProjects` | No fixed docker-java release exists; used only by tests talking to the local Docker daemon | Each Testcontainers / docker-java release |

Also off in Dependency-Check: the .NET assembly analyzer (no .NET code) and Sonatype OSS Index (needs a
registered token; NVD covers Maven artifacts).

## Definition of done (every step)

- Code compiles; `./gradlew check` is green (unit + Testcontainers integration tests + coverage gate).
- Coverage ≥ 80% lines on domain and service layers.
- No high or critical findings from Dependency-Check, Trivy, Semgrep/CodeQL or Gitleaks.
- Flyway migrations included (with RLS policies for new tenant tables).
- OpenAPI and Swagger docs updated: every new endpoint annotated with examples and tried in
  Swagger UI while signed in.
- Cross-tenant isolation test for every new tenant-scoped endpoint.
- CLAUDE.md and docs (architecture, ADRs, ERDs) updated when the design changes.
- No `TODO` without a linked issue.
- Step summary posted: what was built, how to run it, test results, open questions. Then **stop**.
