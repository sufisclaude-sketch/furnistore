# Catalog domain — Phase 1 ERD

Status: **Built in Step 4** · Date: 2026-12-06 · Owner: `catalog-service` (`catalog_db`) ·
Migration: `V2__catalog.sql`

Covers the category tree, tenant-defined attributes, brands, products and their variants (SKUs),
barcodes, product images (metadata; the files are in object storage), price lists and prices, and
the projection of the tenant that catalog needs (currency, country, SKU limit).

## Conventions

- `id uuid` primary key, UUIDv7 from the application; audit columns `created_at`, `created_by`,
  `updated_at`, `updated_by` and `version` (optimistic locking) on every table.
- **Every table** has `tenant_id uuid not null`, RLS enabled and forced, and unique constraints and
  main indexes leading with `tenant_id`. The two GIN indexes (`product.attributes`,
  `product.search_document`) cannot lead with `tenant_id` without an extension; queries using them
  are still limited to the tenant by RLS.
- Names in English and Arabic (`name_en` required, `name_ar` optional).
- The catalog is **tenant-wide**: no table is branch-scoped. Permissions: `product:read` for every
  read, `product:write` for the catalog, `price:manage` for price lists and prices.
- Categories, attributes, brands and price lists are deactivated, never deleted. Products and
  variants are discontinued, never deleted (inventory and billing refer to them).
- Other services refer to `product_variant.id` by value and keep a snapshot fed by `VariantChanged`.

```mermaid
erDiagram
    catalog_tenant ||--o{ category : "(same tenant)"
    category |o--o{ category : "parent of"
    category ||--o{ category_attribute : "asks for"
    attribute_definition ||--o{ category_attribute : "used by"
    category ||--o{ product : "classifies"
    brand |o--o{ product : "makes"
    product ||--|{ product_variant : "sold as"
    product_variant ||--o{ barcode : "scanned by"
    product ||--o{ product_image : "shown by"
    product_variant |o--o{ product_image : "optionally for"
    price_list ||--o{ price : "contains"
    product_variant ||--o{ price : "priced in"

    catalog_tenant {
        uuid id PK
        uuid tenant_id UK
        char2 country "SA, IN"
        char3 currency "prices are in it"
        text status "only ACTIVE tenants write"
        text plan_code
        int max_skus "null = unlimited"
        timestamptz source_occurred_at "older events are ignored"
    }
    category {
        uuid id PK
        uuid tenant_id
        uuid parent_id FK "null = root"
        text code "unique per tenant"
        text name_en
        text name_ar
        text path "/root id/.../own id/"
        int depth "1..4"
        int sort_order
        boolean active
    }
    attribute_definition {
        uuid id PK
        uuid tenant_id
        text code "unique per tenant, e.g. material, fabric"
        text name_en
        text name_ar
        text data_type "TEXT, NUMBER, BOOLEAN, ENUM, DIMENSIONS"
        text unit "e.g. cm, kg"
        jsonb allowed_values "ENUM: value + labelEn + labelAr"
        text level "PRODUCT attribute or VARIANT option"
        boolean active
    }
    category_attribute {
        uuid id PK
        uuid tenant_id
        uuid category_id FK
        uuid attribute_id FK
        boolean required
        int sort_order
    }
    brand {
        uuid id PK
        uuid tenant_id
        text code "unique per tenant"
        text name_en
        text name_ar
        boolean active
    }
    product {
        uuid id PK
        uuid tenant_id
        text code "style number, unique per tenant"
        text name_en
        text name_ar
        text description_en
        text description_ar
        uuid category_id FK
        uuid brand_id FK "optional"
        text tax_category "STANDARD, ZERO_RATED, EXEMPT"
        text hsn_sac_code "4-8 digits; required to activate in India"
        jsonb attributes "PRODUCT-level values"
        text status "DRAFT, ACTIVE, DISCONTINUED"
        tsvector search_document "maintained by the service"
    }
    product_variant {
        uuid id PK
        uuid tenant_id
        uuid product_id FK
        text sku "unique per tenant, upper case"
        jsonb options "VARIANT-level values"
        text options_key "canonical options; unique per product"
        text tracking_mode "SERIALIZED, QUANTITY"
        text uom "EA, SET, M, M2"
        text status "ACTIVE, DISCONTINUED"
        boolean tracking_mode_locked "set from Step 5"
    }
    barcode {
        uuid id PK
        uuid tenant_id
        uuid variant_id FK
        text value "unique per tenant"
        text type "EAN13, UPC_A, CODE128, INTERNAL"
        boolean is_primary
    }
    barcode_sequence {
        uuid id PK
        uuid tenant_id UK
        bigint next_value "INTERNAL barcodes"
    }
    product_image {
        uuid id PK
        uuid tenant_id
        uuid product_id FK
        uuid variant_id FK "optional"
        text object_key "tenants/t/products/p/images/id.ext"
        text content_type "image/jpeg, image/png, image/webp"
        bigint size_bytes "at most 5 MB"
        int sort_order
        boolean is_primary
        text alt_en
        text alt_ar
    }
    price_list {
        uuid id PK
        uuid tenant_id
        text code "unique per tenant; RETAIL created at onboarding"
        text name_en
        text name_ar
        char3 currency "the tenant's, fixed"
        boolean is_default "exactly one per tenant"
        boolean active
    }
    price {
        uuid id PK
        uuid tenant_id
        uuid price_list_id FK
        uuid variant_id FK
        char3 currency "= the list's"
        numeric cost "numeric(19,4); price:manage or finance:read only"
        numeric mrp "optional"
        numeric selling
        numeric min_price "optional"
    }
```

## Rules

| Rule | Where |
|---|---|
| A category tree is at most 4 levels deep; a category cannot move under itself or one of its subcategories (422); moving updates the whole subtree's paths | `Category.placeUnder`, `CategoryService.move` |
| Subcategories inherit their ancestors' attributes; the nearest category's `required` and `sort_order` win | `CategoryService.attributes` |
| Attribute values are checked against their definitions (type, allowed values, unit); PRODUCT values go in `product.attributes`, VARIANT values in `product_variant.options`; otherwise 422 `INVALID_ATTRIBUTE` | `AttributeRules.normalize` |
| A product becomes ACTIVE only with at least one active variant, every required attribute filled in, and an HSN/SAC code when the tenant is in India (422 lists what is missing) | `ProductService.activate` |
| A discontinued product cannot be edited; discontinuing it discontinues its variants; reactivating returns it to DRAFT | `Product`, `ProductService` |
| Only DRAFT or ACTIVE products take new variants; each needs every required VARIANT option, and the option combination is unique per product (409 `DUPLICATE_VARIANT`) | `VariantService.create` |
| A variant is sellable when it and its product are ACTIVE | `VariantAssembler.sellable` |
| The tracking mode can change until `tracking_mode_locked` (409 `TRACKING_MODE_LOCKED`) | `ProductVariant.update` |
| Active variants stay within `max_skus` (409 `PLAN_LIMIT_REACHED`), counted under a lock on the `catalog_tenant` row; a downgrade keeps existing SKUs and refuses new ones and reactivations | `CatalogTenants.reserveSkus` |
| SKU and barcode values are unique per tenant (409); EAN-13 and UPC-A check digits are validated; INTERNAL barcodes are EAN-13 with prefix `20` from the locked sequence; at most 10 barcodes per variant; the first is primary | `Barcode`, `BarcodeService` |
| Prices: amounts ≥ 0, `min_price ≤ selling ≤ mrp` (422), the currency is the list's (422 `CURRENCY_MISMATCH`); a batch of up to 200 is saved all or none | `PriceAmounts`, `PricingService.upsert` |
| `cost` is left out of every response unless the caller has `price:manage` or `finance:read`; `PriceChanged` never carries it | `PricingService.canSeeCost`, `PriceChanged` |
| Exactly one active default price list; the default cannot be deactivated or unset, only replaced | `PriceList`, `PricingService` |
| Images: JPEG, PNG or WebP by content (magic bytes; the file name and declared type are ignored), at most 5 MB (413) and 10 per product (409); the first is primary; read through presigned URLs valid 5 minutes | `UploadInspector`, `ImageService` |
| Writes that need the tenant (currency, country, SKU limit) answer 503 `TENANT_NOT_READY` with `Retry-After` until its `TenantChanged` has arrived | `CatalogTenants.current` |

## Search

`GET /api/v1/products?q=…` uses PostgreSQL full-text search (`simple` configuration: no stemming,
the same for English and Arabic). `product.search_document` holds the code and names, SKUs,
barcodes, brand names, the names of the category and its parents, and attribute and option values
with their ENUM labels in both languages. The service refreshes it on every change, and for all
affected products when a brand, category or attribute label is renamed.

- `q` is split into words (letters and digits only, at most 8) and becomes a prefix query
  (`oslo:* & grey:*`), bound as a parameter. An exact code, SKU or barcode ranks first.
- Filters: `categoryId` (with its subcategories, by path prefix), `brandId`, `status`,
  `attr.<code>=<value>` (jsonb containment, at most 10). Sort: `nameEn`, `code`, `status`,
  `createdAt`, `updatedAt`.
- `GET /api/v1/variants?q=…` (till and scanner): exact SKU or barcode first, then SKU prefix, then
  words; with the default selling price and main image.
- Limits: no Arabic stemming or letter normalisation (أ/ا, ة/ه). Decided 2026-12-07: both come
  later, with OpenSearch.

## Events

All on compacted topics, key `<tenantId>:<aggregateId>`, CloudEvents binary mode.

| Event | Topic | `change` | Content |
|---|---|---|---|
| `ProductChanged` | `furnistore.catalog.product.v1` | CREATED, UPDATED, ACTIVATED, DISCONTINUED, REACTIVATED | the product's fields |
| `VariantChanged` | `furnistore.catalog.variant.v1` | CREATED, UPDATED, DISCONTINUED, REACTIVATED | everything inventory's snapshot needs: SKU, product, names, options, tracking mode, UOM, barcodes, category, brand, tax category, HSN, `sellable`; re-sent for every variant when its product changes |
| `PriceChanged` | `furnistore.catalog.price.v1` | CREATED, UPDATED | list, variant, selling, MRP, minimum; **no cost** |

Consumed: `furnistore.tenant.tenant.v1` (`TenantChanged` → `catalog_tenant`; a new tenant gets the
default `RETAIL` price list and its barcode sequence).
