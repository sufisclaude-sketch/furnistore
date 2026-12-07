package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeFilter;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.shared.domain.Json;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds the product search SQL. Everything the caller sends is a bind parameter; the only text put
 * into the statement comes from fixed fragments here (columns from {@link #SORT_COLUMNS}). Free text
 * becomes a prefix {@code tsquery} of at most {@value #MAX_TOKENS} words made of letters and digits
 * only, so {@code to_tsquery} never sees an operator from the caller.
 */
final class ProductSearchSql {

    static final int MAX_TOKENS = 8;
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "nameEn", "p.name_en",
            "code", "p.code",
            "status", "p.status",
            "createdAt", "p.created_at",
            "updatedAt", "p.updated_at");

    /** An exact SKU, barcode or product code: such hits come first. */
    private static final String EXACT = "(p.code = :exactUpper"
            + " or exists (select 1 from product_variant v where v.product_id = p.id and v.sku = :exactUpper)"
            + " or exists (select 1 from barcode b join product_variant v on v.id = b.variant_id"
            + " where v.product_id = p.id and b.value = :exact))";

    record Sql(String select, String count, Map<String, Object> selectParameters, Map<String, Object> countParameters) {
    }

    private ProductSearchSql() {
    }

    /** {@code "Oslo grey-sofa"} → {@code "oslo:* & grey:* & sofa:*"}; {@code null} if no word is left. */
    static @Nullable String tsQuery(@Nullable String text) {
        if (text == null) {
            return null;
        }
        List<String> tokens = NON_WORD.splitAsStream(text.toLowerCase(Locale.ROOT))
                .filter(token -> !token.isEmpty())
                .distinct()
                .limit(MAX_TOKENS)
                .toList();
        return tokens.isEmpty() ? null : tokens.stream().map(token -> token + ":*").collect(Collectors.joining(" & "));
    }

    /** Ids of matching products for one page, and their total count. */
    static Sql products(ProductQuery query, @Nullable String categoryPath, Sort sort, int limit, long offset) {
        List<String> where = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        String text = query.q() == null || query.q().isBlank() ? null : query.q().strip();
        String tsQuery = tsQuery(text);
        if (text != null) {
            parameters.put("exact", text);
            parameters.put("exactUpper", text.toUpperCase(Locale.ROOT));
            if (tsQuery != null) {
                parameters.put("tsq", tsQuery);
                where.add("(p.search_document @@ to_tsquery('simple', :tsq) or " + EXACT + ")");
            } else {
                where.add(EXACT);
            }
        }
        if (categoryPath != null) {
            where.add("p.category_id in (select c.id from category c where c.path like :categoryPath)");
            parameters.put("categoryPath", categoryPath + "%");
        }
        if (query.brandId() != null) {
            where.add("p.brand_id = :brandId");
            parameters.put("brandId", query.brandId());
        }
        if (query.status() != null) {
            where.add("p.status = :status");
            parameters.put("status", query.status().name());
        }
        for (int i = 0; i < query.attributes().size(); i++) {
            AttributeFilter filter = query.attributes().get(i);
            String parameter = "attr" + i;
            parameters.put(parameter, Json.write(Map.of(filter.code(), filter.value())));
            where.add(filter.level() == AttributeLevel.PRODUCT
                    ? "p.attributes @> cast(:" + parameter + " as jsonb)"
                    : "exists (select 1 from product_variant v where v.product_id = p.id"
                      + " and v.options @> cast(:" + parameter + " as jsonb))");
        }
        String whereClause = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        String orderBy = orderBy(sort, text != null, tsQuery != null);
        Map<String, Object> countParameters = new LinkedHashMap<>(parameters);
        parameters.put("limit", limit);
        parameters.put("offset", offset);
        return new Sql("select p.id from product p" + whereClause + orderBy + " limit :limit offset :offset",
                "select count(*) from product p" + whereClause, parameters, countParameters);
    }

    private static String orderBy(Sort sort, boolean hasText, boolean hasTsQuery) {
        List<String> parts = new ArrayList<>();
        if (sort.isSorted()) {
            for (Sort.Order order : sort) {
                String column = SORT_COLUMNS.get(order.getProperty());
                if (column == null) {
                    throw new DomainException(CommonErrorCode.VALIDATION_FAILED,
                            "Products can be sorted by " + String.join(", ", SORT_COLUMNS.keySet().stream().sorted().toList()));
                }
                parts.add(column + (order.isDescending() ? " desc" : " asc"));
            }
        } else {
            if (hasText) {
                parts.add("case when " + EXACT + " then 0 else 1 end");
            }
            if (hasTsQuery) {
                parts.add("ts_rank(p.search_document, to_tsquery('simple', :tsq)) desc");
            }
            parts.add("p.name_en asc");
        }
        parts.add("p.id asc");
        return " order by " + String.join(", ", parts);
    }
}
