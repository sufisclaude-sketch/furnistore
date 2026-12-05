-- Tenant settings, branches (stores and warehouses) and storage locations. All tenant-owned (RLS).

create table tenant_settings (
    id                           uuid          primary key,
    tenant_id                    uuid          not null,
    timezone                     text          not null,
    default_locale               text          not null check (default_locale in ('en', 'ar')),
    tax_registration_number      text,
    invoice_prefix               text          not null check (invoice_prefix ~ '^[A-Z0-9-]{1,10}$'),
    allow_negative_stock         boolean       not null default false,
    adjustment_approval_amount   numeric(19,4) check (adjustment_approval_amount is null or adjustment_approval_amount >= 0),
    adjustment_approval_currency char(3),
    discount_approval_percent    numeric(5,2)  check (discount_approval_percent is null
                                                      or (discount_approval_percent >= 0 and discount_approval_percent <= 100)),
    logo_object_key              text,
    created_at                   timestamptz   not null,
    created_by                   uuid,
    updated_at                   timestamptz   not null,
    updated_by                   uuid,
    version                      bigint        not null,
    constraint tenant_settings_tenant_uk unique (tenant_id),
    constraint tenant_settings_money check ((adjustment_approval_amount is null) = (adjustment_approval_currency is null))
);

create table branch (
    id            uuid        primary key,
    tenant_id     uuid        not null,
    code          text        not null check (code ~ '^[A-Z0-9][A-Z0-9-]{0,19}$'),
    name          text        not null,
    name_ar       text,
    type          text        not null check (type in ('STORE', 'WAREHOUSE')),
    timezone      text        not null,
    address_line1 text,
    address_line2 text,
    city          text,
    state_code    text,
    postal_code   text,
    active        boolean     not null default true,
    created_at    timestamptz not null,
    created_by    uuid,
    updated_at    timestamptz not null,
    updated_by    uuid,
    version       bigint      not null,
    constraint branch_code_uk unique (tenant_id, code)
);
create index branch_tenant_active_idx on branch (tenant_id, active);

create table location (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    branch_id  uuid        not null references branch (id),
    code       text        not null check (code ~ '^[A-Z0-9][A-Z0-9-]{0,19}$'),
    name       text        not null,
    type       text        not null check (type in ('SHOWROOM', 'STOCKROOM', 'BIN', 'REPAIR', 'IN_TRANSIT')),
    active     boolean     not null default true,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null,
    constraint location_code_uk unique (tenant_id, branch_id, code)
);
create index location_branch_idx on location (tenant_id, branch_id);

alter table tenant_settings enable row level security;
alter table tenant_settings force row level security;
create policy tenant_settings_tenant_isolation on tenant_settings
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table branch enable row level security;
alter table branch force row level security;
create policy branch_tenant_isolation on branch
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table location enable row level security;
alter table location force row level security;
create policy location_tenant_isolation on location
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
