package com.furnistore.catalog.product.application;

import com.furnistore.catalog.category.application.AttributeFilter;
import com.furnistore.catalog.category.domain.AttributeLevel;
import com.furnistore.catalog.product.domain.ProductStatus;
import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductSearchSqlTest {

    @Test
    void shouldTurnWordsIntoPrefixQuery() {
        assertThat(ProductSearchSql.tsQuery("Oslo grey-sofa")).isEqualTo("oslo:* & grey:* & sofa:*");
        assertThat(ProductSearchSql.tsQuery("كنبة رمادي")).isEqualTo("كنبة:* & رمادي:*");
        assertThat(ProductSearchSql.tsQuery("oslo OSLO")).isEqualTo("oslo:*");
    }

    @Test
    void shouldDropOperatorsAndQuotesFromInjectionShapedInput() {
        String query = ProductSearchSql.tsQuery("sofa') | !(x:* & '; drop table product; --");
        assertThat(query).isEqualTo("sofa:* & x:* & drop:* & table:* & product:*");
        assertThat(query).doesNotContain("'", ";", "|", "!", "(", "--");
        assertThat(ProductSearchSql.tsQuery("'&|!():*")).isNull();
        assertThat(ProductSearchSql.tsQuery(null)).isNull();
    }

    @Test
    void shouldLimitTheNumberOfWords() {
        assertThat(ProductSearchSql.tsQuery("a b c d e f g h i j k").split(" & ")).hasSize(ProductSearchSql.MAX_TOKENS);
    }

    @Test
    void shouldBindEveryFilterAsParameter() {
        UUID brand = UUID.randomUUID();
        var filters = List.of(
                new AttributeFilter("material", AttributeLevel.PRODUCT, JsonNodeFactory.instance.stringNode("TEAK")),
                new AttributeFilter("fabric", AttributeLevel.VARIANT, JsonNodeFactory.instance.stringNode("VELVET")));
        var sql = ProductSearchSql.products(new ProductQuery("oslo' or 1=1 --", null, brand, ProductStatus.ACTIVE, filters),
                "/a/b/", Sort.unsorted(), 50, 100);

        assertThat(sql.select()).doesNotContain("oslo", "1=1", "TEAK", "VELVET", brand.toString());
        assertThat(sql.select()).contains("p.attributes @> cast(:attr0 as jsonb)", "v.options @> cast(:attr1 as jsonb)",
                "to_tsquery('simple', :tsq)", "c.path like :categoryPath", "limit :limit offset :offset");
        assertThat(sql.selectParameters()).containsEntry("tsq", "oslo:* & or:* & 1:*")
                .containsEntry("exact", "oslo' or 1=1 --")
                .containsEntry("categoryPath", "/a/b/%")
                .containsEntry("brandId", brand)
                .containsEntry("status", "ACTIVE")
                .containsEntry("attr0", "{\"material\":\"TEAK\"}")
                .containsEntry("attr1", "{\"fabric\":\"VELVET\"}")
                .containsEntry("limit", 50)
                .containsEntry("offset", 100L);
        assertThat(sql.countParameters()).doesNotContainKeys("limit", "offset");
        assertThat(sql.count()).startsWith("select count(*) from product p where ").doesNotContain("order by");
    }

    @Test
    void shouldRankExactMatchesFirstWithoutExplicitSort() {
        var sql = ProductSearchSql.products(new ProductQuery("OSLO-3S-GRY", null, null, null, List.of()), null,
                Sort.unsorted(), 20, 0);
        assertThat(sql.select()).contains("order by case when (p.code = :exactUpper", "ts_rank(", "p.name_en asc, p.id asc");
    }

    @Test
    void shouldSortByAllowedPropertiesOnly() {
        var sql = ProductSearchSql.products(new ProductQuery(null, null, null, null, List.of()), null,
                Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("code")), 20, 0);
        assertThat(sql.select()).endsWith("order by p.updated_at desc, p.code asc, p.id asc limit :limit offset :offset");
        assertThat(sql.select()).doesNotContain(" where ");

        assertThatThrownBy(() -> ProductSearchSql.products(new ProductQuery(null, null, null, null, List.of()), null,
                Sort.by("name_en; drop table product"), 20, 0)).isInstanceOf(DomainException.class);
    }
}
