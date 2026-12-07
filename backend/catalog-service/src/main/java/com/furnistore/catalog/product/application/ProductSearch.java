package com.furnistore.catalog.product.application;

import com.furnistore.catalog.brand.application.BrandService.BrandRenamed;
import com.furnistore.catalog.category.application.AttributeService.AttributeRelabelled;
import com.furnistore.catalog.category.application.CategoryService.CategoryRenamed;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Full-text search over products with PostgreSQL ({@code tsvector}, configuration {@code simple}: no
 * stemming, works the same for English and Arabic words). {@code product.search_document} holds the
 * product's code and names, its SKUs and barcodes, brand and category names (with parent categories)
 * and the labels of its attribute and option values. The service refreshes it on every change,
 * because it spans several tables.
 */
@Component
class ProductSearch {

    /** The text indexed for one product. */
    private static final String DOCUMENT = """
            to_tsvector('simple', concat_ws(' ', p.code, p.name_en, p.name_ar,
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
            """;

    private final EntityManager entityManager;

    ProductSearch(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void refreshProduct(UUID productId) {
        refresh("p.id = :id", productId);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(BrandRenamed event) {
        refresh("p.brand_id = :id", event.brandId());
    }

    /** The category and every category under it carry its name in their products' search text. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(CategoryRenamed event) {
        refresh("p.category_id in (select c.id from category c where strpos(c.path, '/' || cast(:id as text) || '/') > 0)",
                event.categoryId());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(AttributeRelabelled event) {
        refresh("(jsonb_exists(p.attributes, :id) or exists (select 1 from product_variant v"
                + " where v.product_id = p.id and jsonb_exists(v.options, :id)))", event.code());
    }

    private void refresh(String where, Object id) {
        entityManager.flush();
        entityManager.createNativeQuery("update product p set search_document = " + DOCUMENT + " where " + where)
                .setParameter("id", id)
                .executeUpdate();
    }

    @Transactional(readOnly = true)
    Page<UUID> products(ProductQuery query, @Nullable String categoryPath, Pageable pageable) {
        ProductSearchSql.Sql sql = ProductSearchSql.products(query, categoryPath, pageable.getSort(),
                pageable.getPageSize(), pageable.getOffset());
        List<UUID> ids = ids(bind(entityManager.createNativeQuery(sql.select()), sql.selectParameters()).getResultList());
        long total = ((Number) bind(entityManager.createNativeQuery(sql.count()), sql.countParameters())
                .getSingleResult()).longValue();
        return new PageImpl<>(ids, pageable, total);
    }

    /**
     * Variants for a till or scanner: an exact SKU or barcode first, then variants whose SKU starts
     * with the text or whose product matches every word.
     */
    @Transactional(readOnly = true)
    List<UUID> variants(String text, boolean sellableOnly, int limit) {
        String exact = text.strip();
        String tsQuery = ProductSearchSql.tsQuery(exact);
        String exactMatch = "(v.sku = :exactUpper or exists (select 1 from barcode b where b.variant_id = v.id"
                + " and b.value = :exact))";
        String sql = "select v.id from product_variant v join product p on p.id = v.product_id where "
                + (sellableOnly ? "v.status = 'ACTIVE' and p.status = 'ACTIVE' and " : "")
                + "(" + exactMatch + " or v.sku like :skuPrefix escape '!'"
                + (tsQuery == null ? "" : " or p.search_document @@ to_tsquery('simple', :tsq)") + ")"
                + " order by case when " + exactMatch + " then 0 else 1 end, p.name_en, v.sku limit :limit";
        Query query = entityManager.createNativeQuery(sql)
                .setParameter("exact", exact)
                .setParameter("exactUpper", exact.toUpperCase(Locale.ROOT))
                .setParameter("skuPrefix", escapeLike(exact.toUpperCase(Locale.ROOT)) + "%")
                .setParameter("limit", limit);
        if (tsQuery != null) {
            query.setParameter("tsq", tsQuery);
        }
        return ids(query.getResultList());
    }

    private static Query bind(Query query, Map<String, Object> parameters) {
        parameters.forEach(query::setParameter);
        return query;
    }

    private static List<UUID> ids(List<?> rows) {
        return rows.stream().map(row -> row instanceof UUID id ? id : UUID.fromString(row.toString())).toList();
    }

    private static String escapeLike(String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
