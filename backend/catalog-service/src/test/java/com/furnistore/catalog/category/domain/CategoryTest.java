package com.furnistore.catalog.category.domain;

import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.data.TenantScopedEntity;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CategoryTest {

    /** A category as it is after its first save (Hibernate assigns the id). */
    private static Category saved(String code) throws Exception {
        Category category = new Category(code, code, null, 0);
        Field id = TenantScopedEntity.class.getDeclaredField("id");
        id.setAccessible(true);
        id.set(category, UUID.randomUUID());
        return category;
    }

    @Test
    void shouldPlaceANewCategoryUnderItsParent() throws Exception {
        Category livingRoom = saved("LIVING");
        livingRoom.placeUnder(null);
        Category sofas = saved("SOFAS");
        sofas.placeUnder(livingRoom);

        assertThat(sofas.getPath()).isEqualTo("/" + livingRoom.getId() + "/" + sofas.getId() + "/");
        assertThat(sofas.getDepth()).isEqualTo(2);
        assertThat(sofas.lineage()).containsExactly(livingRoom.getId(), sofas.getId());
        assertThat(sofas.isWithin(livingRoom)).isTrue();
        assertThat(livingRoom.isWithin(sofas)).isFalse();
    }

    @Test
    void shouldRejectMovingUnderItselfOrItsSubcategory() throws Exception {
        Category livingRoom = saved("LIVING");
        livingRoom.placeUnder(null);
        Category sofas = saved("SOFAS");
        sofas.placeUnder(livingRoom);

        assertThatThrownBy(() -> livingRoom.placeUnder(sofas)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> livingRoom.placeUnder(livingRoom)).isInstanceOf(DomainException.class);
    }

    @Test
    void shouldLimitTheDepth() throws Exception {
        Category parent = saved("L1");
        parent.placeUnder(null);
        for (int level = 2; level <= Category.MAX_DEPTH; level++) {
            Category child = saved("L" + level);
            child.placeUnder(parent);
            parent = child;
        }
        Category tooDeep = saved("L5");
        Category deepest = parent;
        assertThatThrownBy(() -> tooDeep.placeUnder(deepest)).isInstanceOf(DomainException.class);
    }
}
