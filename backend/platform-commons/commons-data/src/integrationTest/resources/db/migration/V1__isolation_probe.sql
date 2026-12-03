-- Test-only tenant table, protected exactly like production tables.
create table isolation_probe (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    name       text        not null,
    phone      text,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null
);
create index isolation_probe_tenant_idx on isolation_probe (tenant_id);

alter table isolation_probe enable row level security;
alter table isolation_probe force row level security;
create policy isolation_probe_tenant_isolation on isolation_probe
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
