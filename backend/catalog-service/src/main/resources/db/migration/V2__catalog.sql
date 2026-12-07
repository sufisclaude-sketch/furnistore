-- catalog-service, Step 4: categories, attribute definitions, brands, products, variants, barcodes,
-- images, price lists and prices, plus the tenant projection fed by TenantChanged.
-- See docs/domain/catalog-erd.md. Every table: tenant_id, RLS enabled and forced, audit columns,
-- optimistic-lock version, unique constraints and main indexes leading with tenant_id.
-- GIN indexes (jsonb attributes, full-text search) cannot lead with tenant_id without an extension
-- (only pgcrypto is allowed, ADR-0004); queries using them also filter by tenant through RLS.

-- Latest TenantChanged per tenant: currency of prices, country rules (HSN in India), SKU limit.
create table catalog_tenant (
    id                 uuid        primary key,
    tenant_id          uuid        not null,
    country            char(2)     not null,
    currency           char(3)     not null,
    status             text        not null,
    plan_code          text        not null,
    max_skus           int,
    source_occurred_at timestamptz not null,
    created_at         timestamptz not null,
    created_by         uuid,
    updated_at         timestamptz not null,
    updated_by         uuid,
    version            bigint      not null default 0,
    constraint catalog_tenant_one_per_tenant unique (tenant_id)
);

create table category (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    parent_id  uuid        references category (id),
    code       text        not null,
    name_en    text        not null,
    name_ar    text,
    -- Ids from the root down to this category: /<root id>/<child id>/.../<id>/
    path       text        not null,
    depth      int         not null check (depth between 1 and 4),
    sort_order int         not null default 0,
    active     boolean     not null default true,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null default 0,
    constraint category_code_unique unique (tenant_id, code)
);
create index category_tenant_parent_idx on category (tenant_id, parent_id);
create index category_tenant_path_idx on category (tenant_id, path text_pattern_ops);

create table attribute_definition (
    id             uuid        primary key,
    tenant_id      uuid        not null,
    code           text        not null,
    name_en        text        not null,
    name_ar        text,
    data_type      text        not null check (data_type in ('TEXT', 'NUMBER', 'BOOLEAN', 'ENUM', 'DIMENSIONS')),
    unit           text,
    -- ENUM only: [{"value": "TEAK", "labelEn": "Teak", "labelAr": "ساج"}, ...]
    allowed_values jsonb       not null default '[]',
    level          text        not null check (level in ('PRODUCT', 'VARIANT')),
    active         boolean     not null default true,
    created_at     timestamptz not null,
    created_by     uuid,
    updated_at     timestamptz not null,
    updated_by     uuid,
    version        bigint      not null default 0,
    constraint attribute_definition_code_unique unique (tenant_id, code)
);

-- Attributes a category asks for; subcategories inherit them.
create table category_attribute (
    id           uuid        primary key,
    tenant_id    uuid        not null,
    category_id  uuid        not null references category (id),
    attribute_id uuid        not null references attribute_definition (id),
    required     boolean     not null default false,
    sort_order   int         not null default 0,
    created_at   timestamptz not null,
    created_by   uuid,
    updated_at   timestamptz not null,
    updated_by   uuid,
    version      bigint      not null default 0,
    constraint category_attribute_unique unique (tenant_id, category_id, attribute_id)
);
create index category_attribute_tenant_attribute_idx on category_attribute (tenant_id, attribute_id);

create table brand (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    code       text        not null,
    name_en    text        not null,
    name_ar    text,
    active     boolean     not null default true,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null default 0,
    constraint brand_code_unique unique (tenant_id, code)
);

create table product (
    id              uuid        primary key,
    tenant_id       uuid        not null,
    code            text        not null,
    name_en         text        not null,
    name_ar         text,
    description_en  text,
    description_ar  text,
    category_id     uuid        not null references category (id),
    brand_id        uuid        references brand (id),
    tax_category    text        not null check (tax_category in ('STANDARD', 'ZERO_RATED', 'EXEMPT')),
    hsn_sac_code    text,
    attributes      jsonb       not null default '{}',
    status          text        not null check (status in ('DRAFT', 'ACTIVE', 'DISCONTINUED')),
    -- Names, code, SKUs, barcodes, brand and category names; maintained by the service (ProductSearch).
    search_document tsvector    not null default ''::tsvector,
    created_at      timestamptz not null,
    created_by      uuid,
    updated_at      timestamptz not null,
    updated_by      uuid,
    version         bigint      not null default 0,
    constraint product_code_unique unique (tenant_id, code)
);
create index product_tenant_category_idx on product (tenant_id, category_id);
create index product_tenant_brand_idx on product (tenant_id, brand_id);
create index product_tenant_status_name_idx on product (tenant_id, status, name_en);
create index product_attributes_idx on product using gin (attributes jsonb_path_ops);
create index product_search_idx on product using gin (search_document);

create table product_variant (
    id                   uuid        primary key,
    tenant_id            uuid        not null,
    product_id           uuid        not null references product (id),
    sku                  text        not null,
    -- Variant options, e.g. {"fabric": "VELVET", "colour": "GREY"}; options_key is the canonical form.
    options              jsonb       not null default '{}',
    options_key          text        not null,
    tracking_mode        text        not null check (tracking_mode in ('SERIALIZED', 'QUANTITY')),
    uom                  text        not null check (uom in ('EA', 'SET', 'M', 'M2')),
    status               text        not null check (status in ('ACTIVE', 'DISCONTINUED')),
    -- Set by inventory's first stock movement (Step 5); the tracking mode is fixed from then on.
    tracking_mode_locked boolean     not null default false,
    created_at           timestamptz not null,
    created_by           uuid,
    updated_at           timestamptz not null,
    updated_by           uuid,
    version              bigint      not null default 0,
    constraint product_variant_sku_unique unique (tenant_id, sku),
    constraint product_variant_options_unique unique (tenant_id, product_id, options_key)
);
create index product_variant_tenant_sku_prefix_idx on product_variant (tenant_id, sku text_pattern_ops);
create index product_variant_tenant_status_idx on product_variant (tenant_id, status);

create table barcode (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    variant_id uuid        not null references product_variant (id),
    value      text        not null,
    type       text        not null check (type in ('EAN13', 'UPC_A', 'CODE128', 'INTERNAL')),
    is_primary boolean     not null default false,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null default 0,
    constraint barcode_value_unique unique (tenant_id, value)
);
create index barcode_tenant_variant_idx on barcode (tenant_id, variant_id);

-- Next number for INTERNAL barcodes (EAN-13, in-store prefix 2), one row per tenant, locked when used.
create table barcode_sequence (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    next_value bigint      not null,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null default 0,
    constraint barcode_sequence_one_per_tenant unique (tenant_id)
);

create table product_image (
    id           uuid        primary key,
    tenant_id    uuid        not null,
    product_id   uuid        not null references product (id),
    variant_id   uuid        references product_variant (id),
    -- tenants/<tenant>/products/<product>/images/<id>.<ext>; never a name from the client
    object_key   text        not null,
    content_type text        not null,
    size_bytes   bigint      not null,
    sort_order   int         not null default 0,
    is_primary   boolean     not null default false,
    alt_en       text,
    alt_ar       text,
    created_at   timestamptz not null,
    created_by   uuid,
    updated_at   timestamptz not null,
    updated_by   uuid,
    version      bigint      not null default 0
);
create index product_image_tenant_product_idx on product_image (tenant_id, product_id);

create table price_list (
    id         uuid        primary key,
    tenant_id  uuid        not null,
    code       text        not null,
    name_en    text        not null,
    name_ar    text,
    currency   char(3)     not null,
    is_default boolean     not null default false,
    active     boolean     not null default true,
    created_at timestamptz not null,
    created_by uuid,
    updated_at timestamptz not null,
    updated_by uuid,
    version    bigint      not null default 0,
    constraint price_list_code_unique unique (tenant_id, code)
);
-- Exactly one default list per tenant (the one tills use).
create unique index price_list_one_default_idx on price_list (tenant_id) where is_default;

create table price (
    id            uuid          primary key,
    tenant_id     uuid          not null,
    price_list_id uuid          not null references price_list (id),
    variant_id    uuid          not null references product_variant (id),
    currency      char(3)       not null,
    cost          numeric(19, 4) check (cost >= 0),
    mrp           numeric(19, 4) check (mrp >= 0),
    selling       numeric(19, 4) not null check (selling >= 0),
    min_price     numeric(19, 4) check (min_price >= 0),
    created_at    timestamptz   not null,
    created_by    uuid,
    updated_at    timestamptz   not null,
    updated_by    uuid,
    version       bigint        not null default 0,
    constraint price_unique unique (tenant_id, price_list_id, variant_id),
    constraint price_min_not_above_selling check (min_price is null or min_price <= selling),
    constraint price_selling_not_above_mrp check (mrp is null or selling <= mrp)
);
create index price_tenant_variant_idx on price (tenant_id, variant_id);

-- Row-Level Security on every table (ADR-0001).
do
$$
    declare
        t text;
    begin
        foreach t in array array ['catalog_tenant', 'category', 'attribute_definition', 'category_attribute',
            'brand', 'product', 'product_variant', 'barcode', 'barcode_sequence', 'product_image', 'price_list',
            'price']
            loop
                execute format('alter table %I enable row level security', t);
                execute format('alter table %I force row level security', t);
                execute format('create policy %I on %I
                    using (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)
                    with check (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)',
                               t || '_tenant_isolation', t);
            end loop;
    end
$$;
