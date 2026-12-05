-- Platform-level register of tenants and subscription plans (architecture §4).
-- These two tables have NO tenant_id and NO Row-Level Security: a tenant row *is* the tenant.
-- Only platform endpoints (PLATFORM_SUPER_ADMIN, MFA) list them; tenant users read exactly their own
-- tenant row by the id in their token. The smoke test's RLS guard covers every table with tenant_id.

create table plan (
    id           uuid        primary key,
    code         text        not null,
    name         text        not null,
    max_branches int         check (max_branches is null or max_branches > 0),
    max_users    int         check (max_users is null or max_users > 0),
    max_skus     int         check (max_skus is null or max_skus > 0),
    active       boolean     not null default true,
    created_at   timestamptz not null,
    created_by   uuid,
    updated_at   timestamptz not null,
    updated_by   uuid,
    version      bigint      not null,
    constraint plan_code_uk unique (code),
    constraint plan_code_format check (code ~ '^[A-Z][A-Z0-9_]{1,31}$')
);

-- Limits: null = unlimited. Branch and user limits are enforced by tenant-service, SKUs by catalog-service.
insert into plan (id, code, name, max_branches, max_users, max_skus, created_at, updated_at, version) values
    ('0193a0c0-0000-7000-8000-00000000a001', 'STARTER',    'Starter',     2, 10,  2000, now(), now(), 0),
    ('0193a0c0-0000-7000-8000-00000000a002', 'GROWTH',     'Growth',     10, 50, 20000, now(), now(), 0),
    ('0193a0c0-0000-7000-8000-00000000a003', 'ENTERPRISE', 'Enterprise', null, null, null, now(), now(), 0);

create table tenant (
    id                  uuid        primary key,
    alias               text        not null,
    legal_name          text        not null,
    country             char(2)     not null check (country in ('SA', 'IN')),
    currency            char(3)     not null check (currency in ('SAR', 'INR')),
    plan_id             uuid        not null references plan (id),
    status              text        not null check (status in ('PROVISIONING', 'FAILED', 'ACTIVE', 'SUSPENDED', 'CLOSED')),
    failed_step         text,
    idp_organization_id text,
    created_at          timestamptz not null,
    created_by          uuid,
    updated_at          timestamptz not null,
    updated_by          uuid,
    version             bigint      not null,
    constraint tenant_alias_uk unique (alias),
    constraint tenant_alias_format check (alias ~ '^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$')
);
create index tenant_status_idx on tenant (status);
create index tenant_plan_idx on tenant (plan_id);
