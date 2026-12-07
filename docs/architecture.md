# FurniStore — Architecture

Status: **Draft for review** · Date: 2026-12-02 · Scope: Phase 1 (inventory, purchasing/GRN,
billing, admin, dashboard), designed so Phase 2 (sales / walk-in leads) plugs in without rework.

Decisions are recorded in [ADRs](adr/README.md). Pinned versions live in [CLAUDE.md](../CLAUDE.md).

---

## 1. System context

```mermaid
flowchart LR
    subgraph People
        STAFF["Store staff<br/>(admin, manager, clerk, cashier)<br/>Web browser"]
        FLOOR["Floor staff<br/>Flutter app on phone / tablet POS"]
        PADMIN["Platform super-admin<br/>(SaaS owner)"]
    end

    FS[["FurniStore platform"]]

    subgraph External["External systems"]
        IDP["Keycloak<br/>(identity, MFA, organizations)"]
        ZATCA["ZATCA Fatoora<br/>(Saudi e-invoicing)"]
        IRP["India IRP / GSP<br/>(GST e-invoice IRN)"]
        MAIL["Email / SMS provider<br/>(invites, alerts)"]
        PRN["Receipt and label printers<br/>(network / Bluetooth)"]
        AV["Antivirus scanner<br/>(upload hook)"]
    end

    STAFF -->|HTTPS, session cookie| FS
    FLOOR -->|HTTPS, bearer token| FS
    PADMIN -->|HTTPS| FS
    STAFF -.->|login + MFA| IDP
    FLOOR -.->|OIDC + PKCE| IDP
    FS -->|OIDC, Admin API| IDP
    FS -->|clearance / reporting| ZATCA
    FS -->|IRN generation| IRP
    FS -->|notifications| MAIL
    FLOOR -->|ESC/POS, ZPL| PRN
    FS -->|scan files| AV
```

Keycloak runs inside our deployment but is a separate product, so it is shown as external. ZATCA
and IRP integrations are interfaces only in Phase 1 ([ADR-0007](adr/0007-country-tax-and-einvoicing-plugins.md)).

## 2. Containers

```mermaid
flowchart TB
    WEBAPP["web<br/>React SPA served by nginx"]
    MOB["mobile<br/>Flutter app"]

    subgraph Edge
        CDN["CloudFront + WAF<br/>(Route on-prem)"]
        GW["api-gateway<br/>Spring Cloud Gateway (MVC)<br/>BFF, JWT check, rate limit"]
    end

    subgraph Services["Domain services (Spring Boot 4, Java 25)"]
        TEN["tenant-service"]
        CAT["catalog-service"]
        INV["inventory-service"]
        BIL["billing-service"]
    end

    KC["Keycloak"]
    K[("Kafka (KRaft) / MSK")]
    R[("Redis / ElastiCache<br/>sessions, cache, rate limits, idempotency")]
    S3[("Object storage, S3 API<br/>MinIO local and on-prem, S3 on AWS")]

    subgraph DBs["PostgreSQL 18 (one database per service)"]
        DBT[("tenant_db")]
        DBC[("catalog_db")]
        DBI[("inventory_db")]
        DBB[("billing_db")]
        DBK[("keycloak_db")]
    end

    MOB --> CDN
    WEBAPP --> CDN
    CDN --> GW
    CDN --> WEBAPP
    GW --> TEN & CAT & INV & BIL
    GW <--> KC
    GW --> R
    TEN --> DBT
    CAT --> DBC
    INV --> DBI
    BIL --> DBB
    KC --> DBK
    TEN -->|Admin API| KC
    TEN & CAT & INV & BIL <--> K
    CAT & BIL --> S3
    INV & BIL & TEN & CAT --> R
```

## 3. Services and responsibilities

| Service | Responsibilities (Phase 1) |
|---|---|
| **api-gateway** | Single entry point. Routing; BFF for the web app (OAuth2 login, server-side session in Redis, token relay, CSRF); bearer-token validation for mobile; tenant resolution from the JWT; rate limiting per tenant and user; CORS; security headers; aggregated Swagger UI; dashboard fan-out (calls each service's `/dashboard` endpoints and merges results). |
| **tenant-service** (platform) | Tenants and onboarding; subscription plans and limits (branches, users, SKUs); branches; warehouses and storage locations; tenant settings (country, currency, tax registration, invoice prefix, logo, negative-stock policy, approval thresholds); users, invitations and role assignment (Keycloak Admin API); custom roles and role→permission mapping; branch scopes; feature flags. |
| **catalog-service** | Category tree (Living Room > Sofas > L-Shape); brands; products and variants/SKUs (fabric, colour, size, finish); JSONB attributes (dimensions, material, weight, assembly); images; price lists (cost, MRP, selling, minimum); barcodes; tax category and HSN/SAC code; tracking mode (serialized or quantity); search. |
| **inventory-service** | Suppliers; purchase orders; goods receipt notes (GRN); supplier invoices; serialized stock items (serial + QR/barcode; internal serial and printable QR label when there is no manufacturer barcode); quantity-tracked items such as accessories (count per location, moving average cost); stock levels per location; immutable stock movement ledger; reservations; branch-to-branch transfers; adjustments with approval; stock counts; reorder rules and low-stock alerts; damage and repair; per-item lifecycle timeline. |
| **billing-service** | Customers (basic, PII encrypted); quotations; sales invoices; tax via `TaxEngine` plug-in per country; discounts with approval; payments (cash, card, bank transfer, split, partial/advance); credit notes and returns; invoice PDF with QR; gapless invoice numbers per tenant + branch; e-invoicing via `EInvoiceProvider` plug-in per country. |
| **platform-commons** (library) | `TenantContext`, RLS connection hook, Hibernate `@TenantId`; security config and permission evaluator; audit logging; RFC 9457 error handler; idempotency filter; outbox / inbox; `Money`; pagination; OpenAPI conventions; Testcontainers test kit. |

**Dashboard**: each service exposes read-only `/api/v1/dashboard/*` endpoints over its own data
(stock value, low stock, aging stock, movers, today's sales, outstanding payments, recent
movements). The gateway aggregates them. A separate reporting service with its own read store is
deferred until cross-service reports need it.

**Phase 2**: `sales-service` (leads, visits, follow-ups, customisation requests) reuses billing
customers, catalog products, inventory reservations and billing invoices through the same APIs and events.

## 4. Data ownership

Each service owns its data. Nobody else reads its database. Other services get data through the
service's API (synchronous) or by keeping a local, read-only projection fed by its events.

| Owner | Owns (source of truth) | Projections it keeps from others |
|---|---|---|
| tenant-service | `plan`, `tenant` (platform-level, no RLS), `tenant_settings`, `branch` (stores and warehouses), `location`, `tenant_feature_flag`, `tenant_user` (membership; no PII), `tenant_role`, `tenant_role_permission`, `tenant_user_role` (role + branch scope) — see [tenant ERD](domain/tenant-erd.md) | — |
| catalog-service | category, attribute_definition, category_attribute, brand, product, product_variant, barcode, barcode_sequence, product_image (metadata), price_list, price — see [catalog ERD](domain/catalog-erd.md) | catalog_tenant (country, currency, status, SKU limit from `TenantChanged`) |
| inventory-service | supplier, purchase_order, goods_receipt, supplier_invoice, stock_item, stock_level, stock_movement, stock_reservation, stock_transfer, stock_adjustment, stock_count, reorder_rule, low_stock_alert, repair_order | product_variant_snapshot (catalog), location_snapshot (tenant) |
| billing-service | customer, quotation, invoice, invoice_line, tax_line, payment, credit_note, invoice_number_series, einvoice_submission | product snapshot at sale time (catalog), tenant settings (tenant) |
| Keycloak | credentials, MFA devices, sessions, organizations (one per tenant), organization membership | — |
| Object storage | binary files: product images, invoice PDFs, e-invoice XML, labels | metadata rows stay in the owning service |

Every service also has `event_publication` (outbox, platform migration V2 from commons-messaging),
`processed_event` (inbox, platform migration V3, used by every event consumer) and `audit_log`
tables from platform-commons.

## 5. Synchronous vs asynchronous communication

Rule: **synchronous** when the caller needs the answer to finish the user's request;
**asynchronous** (Kafka events through the outbox) for everything that can happen after commit.

### 5.1 Synchronous calls (REST over HTTP, Spring HTTP service clients)

| Caller → callee | Call | Why sync |
|---|---|---|
| gateway → all services | user requests, dashboard fan-out | user is waiting |
| tenant → Keycloak Admin API | create organization, invite user, assign membership | user is waiting; failure must be visible |
| billing → catalog | current price, tax category, HSN for lines on a draft invoice | price must be authoritative at sale time (cached in Redis, 60 s) |
| billing → inventory | `POST /reservations` (reserve serials/qty) when issuing an invoice | must not sell stock that is not there |
| inventory → catalog | validate variant + tracking mode on PO/GRN creation | user is waiting (projection used for display) |
| any service → tenant | `GET /api/v1/me` with the caller's token: access snapshot (permissions + branch scope), cached 60 s | needed to authorize the request |

All sync calls propagate the caller's JWT (token relay), carry the trace context, use timeouts
(2 s default), retries only on idempotent calls, and a circuit breaker.

### 5.2 Asynchronous events (Kafka, at-least-once, idempotent consumers)

| Producer | Events | Consumers |
|---|---|---|
| tenant | `TenantChanged` (ONBOARDED, STATUS_CHANGED, PLAN_CHANGED, FEATURES_CHANGED; carries plan limits incl. max SKUs) on `furnistore.tenant.tenant.v1`; `SettingsChanged` on `.settings.v1`; `BranchChanged` on `.branch.v1`; `LocationChanged` on `.location.v1`; `AccessChanged` (one user, or the whole tenant when a role changes) on `.access.v1` | catalog, inventory, billing (projections from Step 4); every service's access-snapshot cache (eviction, live now) |
| catalog | `ProductChanged` (CREATED, UPDATED, ACTIVATED, DISCONTINUED, REACTIVATED) on `furnistore.catalog.product.v1`; `VariantChanged` (CREATED, UPDATED, DISCONTINUED, REACTIVATED; the full snapshot incl. `sellable`) on `.variant.v1`; `PriceChanged` (no cost) on `.price.v1` | inventory (variant snapshot, Step 5), billing (cache eviction) |
| inventory | `GoodsReceived`, `StockMovementRecorded`, `StockLevelChanged`, `LowStockDetected`, `TransferDispatched`, `TransferReceived`, `AdjustmentApproved`, `ReservationExpired` | billing (availability hints), notifications later, dashboard caches |
| billing | `InvoiceIssued`, `InvoiceVoided`, `CreditNoteIssued`, `PaymentReceived` | inventory (turn reservation into `SALE` movement, `RETURN` on credit note) |

State topics (tenant, settings, branch, location, product, variant, price) are **compacted**: Kafka
keeps the latest event per key forever, so a service that starts later, or rebuilds a projection,
still learns every aggregate. Consumers implement `IntegrationEventConsumer` (commons-messaging):
group `<service>.<consumer>`, the event handled in one transaction with its `processed_event` row
(duplicates skipped), retries with backoff, then the dead-letter topic `<topic>.<group>.dlt`. See
ADR-0003.

### 5.3 Example: issuing an invoice (saga with reservation)

```mermaid
sequenceDiagram
    autonumber
    participant UI as Web / Tablet POS
    participant GW as api-gateway
    participant BIL as billing-service
    participant CAT as catalog-service
    participant INV as inventory-service
    participant K as Kafka

    UI->>GW: POST /api/v1/invoices (Idempotency-Key)
    GW->>BIL: forward + bearer JWT
    BIL->>CAT: GET prices, tax category (cached)
    BIL->>INV: POST /reservations (invoice draft id, serials / qty)
    INV-->>BIL: 201 reservation (expires in 15 min)
    BIL->>BIL: TaxEngine(country) → totals<br/>next gapless number (row lock)<br/>save invoice + outbox row (one tx)
    BIL-->>GW: 201 invoice
    GW-->>UI: 201 invoice
    BIL-)K: InvoiceIssued (from outbox)
    K-)INV: InvoiceIssued
    INV->>INV: reservation → SALE movements<br/>(idempotent by event id)
    Note over INV: If no InvoiceIssued arrives,<br/>the reservation expires and is released
```

## 6. Tenancy model

Details and trade-offs: [ADR-0001](adr/0001-tenancy-model.md).

- `app.tenancy.mode = SHARED`: one database per service, every tenant table has `tenant_id`,
  PostgreSQL RLS enabled and **forced**; the app connects as a non-owner role.
- `app.tenancy.mode = DEDICATED`: same schema, same RLS, but the database (and normally the whole
  installation) belongs to one tenant. Used for intranet/on-prem and premium tenants.
- Tenant identity comes **only** from the validated JWT (`organization` claim mapped to `tenant_id`).
  Branch comes from `X-Branch-Id`, checked against the user's branch scope.

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as api-gateway
    participant S as inventory-service
    participant PG as PostgreSQL (RLS)

    C->>GW: request (cookie or bearer)
    GW->>GW: validate JWT, resolve tenant from claim,<br/>rate limit (tenant, user)
    GW->>S: request + bearer JWT + X-Branch-Id
    S->>S: validate JWT, TenantContextFilter: tenant from token,<br/>permissions from access snapshot, X-Branch-Id in scope,<br/>bind TenantContext (Java ScopedValue)
    S->>S: method security @authz.can('stock:adjust')
    S->>PG: acquire connection: set_config('app.tenant_id', tid, false)
    S->>PG: SELECT ... FROM stock_item WHERE tenant_id = tid (Hibernate @TenantId)
    PG-->>S: RLS keeps only rows of the tenant in app.tenant_id
    S->>PG: release connection: clear app.tenant_id before it returns to the pool
```

Two layers protect every query: Hibernate `@TenantId` adds the filter, and RLS rejects anything
that slips through. Missing tenant context = no rows and no inserts: policies compare with
`nullif(current_setting('app.tenant_id', true), '')::uuid`, which is NULL when no tenant is set.

How it is built (Step 2, `platform-commons`):

- **`TenantContext`** (commons-security) is a record bound per request with a Java 25 `ScopedValue`
  by `TenantContextFilter`, right after JWT validation. Background work binds it with
  `TenantContext.runAs(...)`. No ThreadLocal, so nothing leaks between requests on virtual threads.
- **Connection hook** (commons-data): a Hibernate `MultiTenantConnectionProvider` sets
  `app.tenant_id` when Hibernate acquires a connection and clears it on release. Plain JDBC outside
  Hibernate gets no tenant and therefore sees nothing (fail-closed).
- **`TenantScopedEntity`** base class: UUIDv7 id, `@TenantId tenant_id`, audit columns, `@Version`.
- **Audit log**: platform table `audit_log` in every service database, migrated with its own Flyway
  history (`flyway_platform_history`) after the service's migrations. Hibernate listeners record
  create/update/delete with before/after values (`@AuditMasked` PII shows `***`); `AuditTrail.record`
  records business actions. A trigger rejects UPDATE, DELETE and TRUNCATE (append-only).
- **Tests** connect as the non-owner app role (superusers bypass RLS), and every service's smoke test
  fails if a table with `tenant_id` lacks enabled + forced RLS and a policy.

## 7. Authentication and authorization

Details: [ADR-0002](adr/0002-identity-provider.md).

### 7.1 Web app via BFF (no tokens in the browser)

```mermaid
sequenceDiagram
    autonumber
    participant B as Browser (SPA)
    participant GW as api-gateway (BFF, confidential client)
    participant KC as Keycloak
    participant V as Redis (Spring Session)
    participant S as Service

    B->>GW: GET /api/v1/me (no session)
    GW-->>B: 401
    B->>GW: navigate /oauth2/authorization/keycloak
    GW-->>B: 302 to Keycloak (code flow + PKCE, state, nonce)
    B->>KC: login (password + TOTP / passkey), pick organization
    KC-->>B: 302 /login/oauth2/code/keycloak?code=...
    B->>GW: callback with code
    GW->>KC: exchange code (client auth + PKCE verifier)
    KC-->>GW: access (5 min), refresh (rotating), ID token
    GW->>V: store tokens in server-side session
    GW-->>B: Set-Cookie __Host-FS_SESSION (HttpOnly, Secure, SameSite=Strict) + XSRF-TOKEN cookie
    B->>GW: POST /api/v1/... (cookie + X-XSRF-TOKEN header)
    GW->>GW: CSRF check, refresh token if near expiry, rate limit
    GW->>S: request + Authorization: Bearer (relay), no cookie, no CSRF header
```

Gateway implementation (Step 2): two filter chains in `GatewaySecurityConfiguration`.

- **Bearer chain**: `/api/**` with `Authorization: Bearer` (mobile, Swagger "Authorize"). JWT
  validated at the gateway and again in the service; header passed through; stateless; no CSRF.
- **Browser (BFF) chain**: everything else. `oauth2Login` with PKCE (the Keycloak client requires
  S256), tokens in the Spring Session (Redis), `csrf.spa()` with a Secure SameSite=Strict
  `XSRF-TOKEN` cookie, `SessionTokenRelayFilter` puts the session's access token (refreshed when
  needed) on API calls and strips `Cookie` and `X-XSRF-TOKEN`. API calls without a session get
  401 problem+json, never a login redirect.
- **Logout** is `POST /logout` with the CSRF header, answered by a redirect to Keycloak's
  end-session endpoint. The web app must submit it as a top-level form (navigation), not XHR:
  only a navigation follows that redirect and ends the Keycloak SSO session too. A form cannot set
  a header, so it sends the token as `_csrf`, masked the way Spring Security expects
  (base64url of `random || random XOR token`); a raw cookie value in a form is refused.
- **Swagger UI sign-in** (dev and staging, 2026-12-07): `furnistore-session.js`, appended to Swagger
  UI by the gateway, shows a bar with Sign in / Sign out. Sign in opens `GET /swagger-ui/sign-in`,
  which needs a session, so the browser goes to Keycloak and back (only this request is saved and
  returned to after login), then to Swagger UI. "Try it out" then uses the session like the web app
  (springdoc `swagger-ui.csrf` echoes the CSRF cookie). This works where Swagger's "Authorize" popup
  cannot (embedded browsers that load the popup in the same tab).
- **Rate limits** (Bucket4j on Redis, both chains): per user and per tenant, 429 problem+json with
  `Retry-After`. If Redis is down, requests are allowed and a warning is logged.
- **Headers**: CSP `default-src 'none'; frame-ancestors 'none'` on `/api/**`, `X-Frame-Options: DENY`,
  `nosniff`, `Referrer-Policy: no-referrer`, HSTS on HTTPS.

`SameSite=Strict` only works because Keycloak and the app share one registrable domain
(e.g. `auth.example.com` and `app.example.com`); the OIDC redirect back is then a same-site
navigation. This is a deployment requirement for SaaS and intranet installs alike.

### 7.2 Mobile app via OIDC Authorization Code + PKCE

```mermaid
sequenceDiagram
    autonumber
    participant M as Flutter app (public client)
    participant SB as System browser
    participant KC as Keycloak
    participant GW as api-gateway
    participant S as Service

    M->>SB: open authorize URL (code_challenge S256)
    SB->>KC: login + MFA, pick organization
    KC-->>M: redirect to app scheme with code (claimed https link)
    M->>KC: token request (code + code_verifier)
    KC-->>M: access (5 min) + refresh (rotating, reuse detection)
    M->>M: store tokens in secure storage, biometric unlock
    M->>GW: API call with Authorization: Bearer
    GW->>GW: validate JWT, rate limit
    GW->>S: forward bearer
```

### 7.3 Authorization

- Keycloak holds **identity**: users, credentials, MFA, organizations (= tenants), membership, and
  coarse realm roles (`PLATFORM_SUPER_ADMIN`).
- tenant-service holds **authorization**: tenant roles (built-in `TENANT_ADMIN`, `STORE_MANAGER`,
  `INVENTORY_CLERK`, `PURCHASE_OFFICER`, `CASHIER`, `ACCOUNTANT`, `VIEWER`, plus custom roles),
  role → permission mapping, user → branch scope.
- Services resolve an **access snapshot** `(tenantId, userId) → {permissions, branchIds}` by calling
  tenant-service `GET /api/v1/me` **with the caller's own token** (so the lookup is tenant-scoped
  too), cached in-process (Caffeine) for 60 s. Every change to roles or assignments publishes
  `AccessChanged`; each service instance listens on `furnistore.tenant.access.v1` and
  `furnistore.tenant.tenant.v1` (own consumer group per instance, latest offset) and evicts the
  user's or the whole tenant's snapshots, so changes apply within seconds. The 60 s expiry stays as
  the safety net when Kafka is late. If tenant-service cannot answer, requests fail closed with 503.
  tenant-service reads its own database instead (no cache).
- **Tenant status gate**: the snapshot carries the tenant's status. Anything but `ACTIVE`
  (suspended, closed, still onboarding, or unknown to tenant-service) is refused in every service
  with 403 `TENANT_INACTIVE`. Platform administrators are not affected.
- **No privilege escalation** in tenant administration: a caller can only grant, change or remove
  roles whose permissions they hold, and only for branches in their own scope (tenant-wide
  assignments need a tenant-wide caller). `TENANT_ADMIN` always applies to every branch and the
  tenant always keeps at least one (409 `LAST_TENANT_ADMIN`). A branch that is unknown, inactive
  or belongs to another tenant in a role assignment is 422 `BUSINESS_RULE_VIOLATION` ("unknown or
  inactive branch"), the same answer for all three, so nothing is revealed (decided 2026-12-05).
- **Who sees which members** (decided 2026-12-05): a caller whose roles cover every branch sees all
  members of the tenant; a branch-scoped caller (e.g. a branch manager) sees only members holding a
  role in one of their branches. Everyone else is 404 to them on every `/api/v1/users` endpoint, so
  tenant-wide staff and deactivated members (no roles left) are managed by all-branches callers.
- **Plan limits under concurrency**: adding a branch or user locks the tenant row
  (`select … for update`) in the inserting transaction before counting, so two requests cannot both
  take the last place; a plan change takes the same lock.
- A tenant role can never grant platform permissions; `platform:*` comes only from the
  `PLATFORM_SUPER_ADMIN` realm role.
- Code checks permissions only, through the `authz` bean:
  `@PreAuthorize("@authz.can('product:write')")`, `@PreAuthorize("@authz.canInBranch('stock:adjust', #branchId)")`.
  An ArchUnit rule rejects any other `@PreAuthorize` expression.
- **MFA in code**: administrative permissions (`tenant:update`, `branch:manage`, `user:invite`,
  `user:manage`, `role:manage`, `platform:*`) are granted only if the token's `amr` claim shows a
  second factor (`otp`, `hwk`, ...), otherwise 403 `MFA_REQUIRED`. Keycloak's browser flow tags
  password as `pwd`, TOTP as `otp` and passkeys as `hwk` for the SSO session (at most 1 h, 15 min idle).
- Errors: 401 `UNAUTHENTICATED`, 403 `TENANT_NOT_SELECTED` (token with zero or several tenants),
  403 `BRANCH_NOT_ALLOWED`, 403 `ACCESS_DENIED`, 403 `MFA_REQUIRED`, 403 `TENANT_INACTIVE`,
  503 `SERVICE_UNAVAILABLE`.

## 8. Deployment view

### 8.0 Local development (current target)

Everything runs on a developer machine with Docker Compose (`infra/docker-compose/`). Services run
from the IDE or as containers. The AWS move (8.1) happens after local testing is done.

```mermaid
flowchart LR
    DEV["Browser / emulator"] --> VITE["web dev server<br/>Vite :5173<br/>(proxies /api, /oauth2, /login)"]
    DEV --> GW
    VITE --> GW["api-gateway :8080"]
    GW --> TEN["tenant :8081"] & CAT["catalog :8082"] & INV["inventory :8083"] & BIL["billing :8084"]
    GW <--> KC["Keycloak :8180<br/>(realm import)"]

    subgraph Compose["docker compose"]
        PG[("PostgreSQL 18 :5432 (POSTGRES_HOST_PORT)<br/>one database per service")]
        KAF[("Kafka 4.2 KRaft :9092<br/>single broker")]
        RED[("Redis 8 :6379")]
        MIN[("MinIO :9000")]
        OBS["OTel Collector, Prometheus,<br/>Grafana :3000, Loki, Tempo"]
        KC
    end

    TEN & CAT & INV & BIL --> PG
    KC --> PG
    TEN & CAT & INV & BIL <--> KAF
    GW & TEN & CAT & INV & BIL --> RED
    CAT & BIL --> MIN
    TEN & CAT & INV & BIL & GW --> OBS
```

- Gateway and Keycloak are both on `localhost` (different ports), which is the same site, so the
  `SameSite=Strict` BFF cookie works locally without extra DNS setup.
- Actuator runs on a separate management port per service (gateway 9080, services 9081–9084), not routed by the gateway.
- The PostgreSQL host port is `POSTGRES_HOST_PORT` in `.env` (default 5432) for machines that already run PostgreSQL.
- The gateway forwards `X-Forwarded-*` only for trusted proxies (`GATEWAY_TRUSTED_PROXIES`, loopback locally), so specs fetched through it advertise the gateway URL and Swagger "Try it out" goes through the gateway.
- Local secrets live in an untracked `.env` file; `.env.example` with dummy values is committed.
- Seed data (Step 7): 2 demo tenants (one Saudi, one Indian), 3 branches, 200 products.

### 8.1 AWS (SaaS) — after local testing

```mermaid
flowchart TB
    U["Users"] --> CF["CloudFront + AWS WAF"]
    CF --> ALB["ALB (AWS Load Balancer Controller)"]

    subgraph VPC["VPC (3 AZs)"]
        subgraph Public["Public subnets"]
            ALB
            NAT["NAT gateways"]
        end
        subgraph Private["Private subnets — EKS"]
            subgraph NS["namespace furnistore"]
                WEB["web (nginx) x2"]
                GW["api-gateway x2+ (HPA)"]
                TEN["tenant-service x2"]
                CAT["catalog-service x2"]
                INV["inventory-service x2+"]
                BIL["billing-service x2+"]
            end
            subgraph NSI["namespace identity"]
                KC["Keycloak x2 (Operator)"]
            end
            subgraph NSO["namespace observability"]
                OTEL["OTel Collector, Prometheus,<br/>Grafana, Loki, Tempo"]
            end
            ESO["External Secrets Operator"]
        end
        subgraph Data["Data subnets"]
            RDS[("Aurora PostgreSQL 18<br/>(Multi-AZ)")]
            MSK[("Amazon MSK 4.2 (KRaft)")]
            EC[("ElastiCache (Redis)")]
        end
    end

    S3[("S3 (SSE-KMS)")]
    SM["Secrets Manager + KMS"]

    ALB --> WEB & GW
    ALB --> KC
    GW --> TEN & CAT & INV & BIL
    TEN & CAT & INV & BIL & KC --> RDS
    TEN & CAT & INV & BIL --> MSK
    GW & TEN & CAT & INV & BIL --> EC
    CAT & BIL --> S3
    ESO --> SM
```

- Routing: `/` → web, `/api/**`, `/oauth2/**`, `/login/**`, `/logout` → gateway, `auth.` host → Keycloak.
- Services are reachable only inside the cluster (NetworkPolicies, default deny).
- Pods use IRSA / EKS Pod Identity for S3, MSK and Secrets Manager; no static AWS keys.
- Infra as code: Terraform (VPC, EKS, Aurora, MSK, ElastiCache, S3, KMS, Secrets Manager,
  CloudFront, WAF). Apps: Helm charts, one per service, plus an umbrella chart.

### 8.2 Intranet / on-prem (Kubernetes or OpenShift, single tenant)

Same images and Helm charts with `values-onprem.yaml`, `app.tenancy.mode=DEDICATED`.

| AWS | On-prem equivalent |
|---|---|
| CloudFront + WAF + ALB | Ingress controller or OpenShift Route (+ client WAF if any) |
| Aurora PostgreSQL | PostgreSQL 18 operator (CloudNativePG or Crunchy) or client-managed PostgreSQL |
| MSK | Strimzi Kafka operator (KRaft), 1–3 brokers. Kafka is the only supported broker, even for small installs |
| ElastiCache | Redis (single instance or Sentinel) |
| S3 | MinIO (Chainguard image, see ADR-0009), or the client's existing S3-compatible store |
| Secrets Manager | HashiCorp Vault or Kubernetes Secrets (sealed) via External Secrets Operator |
| IRSA | Kubernetes service accounts + static credentials from Vault |

OpenShift specifics: images run as arbitrary non-root UID (restricted-v2 SCC), no privileged
init containers, Routes with edge or re-encrypt TLS.

## 9. Cross-cutting concerns

- **Observability**: OpenTelemetry traces (OTLP) and Micrometer metrics, tagged with `tenantId`.
  Per-tenant dashboards and SLOs in Grafana. Logs in Loki with trace correlation.
- **Resilience**: timeouts, retries (idempotent only), circuit breakers on sync calls; outbox makes
  event publishing survive Kafka outages; consumers are idempotent via `processed_event`.
- **Idempotency**: `Idempotency-Key` stored in Redis (24 h) with the response hash; replays return the stored response.
- **Files**: uploads go to the owning service (the gateway streams multipart bodies through without
  parsing them), are checked (type by magic bytes, size, AV hook; `commons-storage`), then stored in
  object storage under `tenants/{tenantId}/...` with a generated name; downloads through pre-signed
  URLs valid 5 minutes. Each service has its own bucket and storage user (ADR-0009).
- **Localization**: API returns message codes; clients translate. Invoice PDFs are bilingual
  (Arabic + English) where the country requires it.
- **Backups**: Aurora PITR (35 days) and S3 versioning in SaaS; documented backup jobs for on-prem.
