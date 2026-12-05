-- Tenant members and feature flags. Identity (email, password, MFA) stays in Keycloak: tenant_user
-- keeps only the user id, a display name and the membership status (no PII copied, rule 8).

create table tenant_user (
    id             uuid        primary key,
    tenant_id      uuid        not null,
    user_id        uuid        not null,
    display_name   text        not null,
    status         text        not null check (status in ('INVITED', 'ACTIVE', 'DEACTIVATED')),
    invited_at     timestamptz,
    invite_sent_at timestamptz,
    activated_at   timestamptz,
    deactivated_at timestamptz,
    created_at     timestamptz not null,
    created_by     uuid,
    updated_at     timestamptz not null,
    updated_by     uuid,
    version        bigint      not null,
    constraint tenant_user_uk unique (tenant_id, user_id)
);
create index tenant_user_status_idx on tenant_user (tenant_id, status);

create table tenant_feature_flag (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    flag       text        not null check (flag ~ '^[a-z][a-z0-9-]{1,63}$'),
    enabled    boolean     not null,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null,
    constraint tenant_feature_flag_uk unique (tenant_id, flag)
);

alter table tenant_user enable row level security;
alter table tenant_user force row level security;
create policy tenant_user_tenant_isolation on tenant_user
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table tenant_feature_flag enable row level security;
alter table tenant_feature_flag force row level security;
create policy tenant_feature_flag_tenant_isolation on tenant_feature_flag
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
