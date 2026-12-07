package com.furnistore.catalog.shared.api;

import com.furnistore.commons.core.error.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRequestsTest {

    @Test
    void shouldReadSortInBothSpellings() {
        assertThat(PageRequests.of(0, 50, List.of("updatedAt,desc")).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("updatedAt")));
        assertThat(PageRequests.of(0, 50, List.of("updatedAt", "desc", "code")).getSort())
                .isEqualTo(Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("code")));
        assertThat(PageRequests.of(2, 20, null)).satisfies(page -> {
            assertThat(page.getPageNumber()).isEqualTo(2);
            assertThat(page.getPageSize()).isEqualTo(20);
            assertThat(page.getSort().isUnsorted()).isTrue();
        });
    }

    @Test
    void shouldRejectUnknownDirection() {
        assertThatThrownBy(() -> PageRequests.of(0, 50, List.of("code,sideways"))).isInstanceOf(DomainException.class);
    }
}
