-- The text indexed for one product (ProductSearch): its code and names, SKUs and barcodes, brand and
-- category names (with parent categories) and the labels of its attribute and option values.
-- A function, so every statement that refreshes product.search_document is one fixed query.
-- SECURITY INVOKER (the default): the caller's row-level security applies to every table it reads.
create function product_search_document(p product) returns tsvector
    language sql
    stable
as
$$
select to_tsvector('simple', concat_ws(' ', p.code, p.name_en, p.name_ar,
    (select string_agg(v.sku, ' ') from product_variant v where v.product_id = p.id),
    (select string_agg(b.value, ' ') from barcode b join product_variant v on v.id = b.variant_id
      where v.product_id = p.id),
    (select concat_ws(' ', br.name_en, br.name_ar) from brand br where br.id = p.brand_id),
    (select string_agg(concat_ws(' ', c.name_en, c.name_ar), ' ') from category own
      join category c on strpos(own.path, '/' || cast(c.id as text) || '/') > 0 where own.id = p.category_id),
    (select string_agg(concat_ws(' ', o.value #>> '{}', av ->> 'labelEn', av ->> 'labelAr'), ' ')
      from (select e.key, e.value from jsonb_each(p.attributes) e
            union all
            select e.key, e.value from product_variant v cross join jsonb_each(v.options) e
              where v.product_id = p.id) o
      left join attribute_definition d on d.code = o.key and d.data_type = 'ENUM'
      left join lateral jsonb_array_elements(coalesce(d.allowed_values, cast('[]' as jsonb))) av
        on av ->> 'value' = o.value #>> '{}'
      where jsonb_typeof(o.value) = 'string')))
$$;
