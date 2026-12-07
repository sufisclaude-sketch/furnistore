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
 * and the labels of its attribute and option values, computed by the SQL function
 * {@code product_search_document} (migration V3). The service refreshes it on every change, because
 * it spans several tables. Each refresh is one fixed statement with bind parameters.
 */
@Component
class ProductSearch {

    private static final String REFRESH_PRODUCT = """
            update product p set search_document = product_search_document(p)
            where p.id = :id""";

    private static final String REFRESH_BRAND = """
            update product p set search_document = product_search_document(p)
            where p.brand_id = :id""";

    /** The category and every category under it carry its name in their products' search text. */
    private static final String REFRESH_CATEGORY = """
            update product p set search_document = product_search_document(p)
            where p.category_id in (select c.id from category c
                                    where strpos(c.path, '/' || cast(:id as text) || '/') > 0)""";

    private static final String REFRESH_ATTRIBUTE = """
            update product p set search_document = product_search_document(p)
            where jsonb_exists(p.attributes, :id)
               or exists (select 1 from product_variant v where v.product_id = p.id and jsonb_exists(v.options, :id))""";

    private final EntityManager entityManager;

    ProductSearch(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void refreshProduct(UUID productId) {
        refresh(REFRESH_PRODUCT, productId);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(BrandRenamed event) {
        refresh(REFRESH_BRAND, event.brandId());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(CategoryRenamed event) {
        refresh(REFRESH_CATEGORY, event.categoryId());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    void on(AttributeRelabelled event) {
        refresh(REFRESH_ATTRIBUTE, event.code());
    }

    /** @param statement one of the fixed {@code REFRESH_*} statements */
    private void refresh(String statement, Object id) {
        entityManager.flush();
        entityManager.createNativeQuery(statement)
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
