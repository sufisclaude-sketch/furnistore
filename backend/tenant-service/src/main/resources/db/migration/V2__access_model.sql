-- Tenant roles, their permissions and user assignments (CLAUDE.md security rule 4).
-- Identity lives in Keycloak; authorization lives here. All three tables are tenant-owned (RLS).

create table tenant_role (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    code       text        not null,
    name       text        not null,
    built_in   boolean     not null default false,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null,
    constraint tenant_role_code_uk unique (tenant_id, code)
);

create table tenant_role_permission (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    role_id    uuid        not null references tenant_role (id) on delete cascade,
    permission text        not null,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null,
    constraint tenant_role_permission_uk unique (tenant_id, role_id, permission)
);
create index tenant_role_permission_role_idx on tenant_role_permission (tenant_id, role_id);

-- branch_id null = the role applies to every branch of the tenant.
create table tenant_user_role (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    user_id    uuid        not null,
    role_id    uuid        not null references tenant_role (id) on delete cascade,
    branch_id  uuid,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null,
    constraint tenant_user_role_uk unique nulls not distinct (tenant_id, user_id, role_id, branch_id)
);
create index tenant_user_role_user_idx on tenant_user_role (tenant_id, user_id);

alter table tenant_role enable row level security;
alter table tenant_role force row level security;
create policy tenant_role_tenant_isolation on tenant_role
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table tenant_role_permission enable row level security;
alter table tenant_role_permission force row level security;
create policy tenant_role_permission_tenant_isolation on tenant_role_permission
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table tenant_user_role enable row level security;
alter table tenant_user_role force row level security;
create policy tenant_user_role_tenant_isolation on tenant_user_role
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
