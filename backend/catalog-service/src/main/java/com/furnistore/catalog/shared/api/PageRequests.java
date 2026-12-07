package com.furnistore.catalog.shared.api;

import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;

/** {@code page}, {@code size} and {@code sort=property[,asc|desc]} (repeatable) as a page request. */
public final class PageRequests {

    private PageRequests() {
    }

    public static PageRequest of(int page, int size, @Nullable List<String> sort) {
        List<Sort.Order> orders = new ArrayList<>();
        if (sort != null) {
            for (int i = 0; i < sort.size(); i++) {
                String property = sort.get(i).strip();
                Sort.Direction direction = Sort.Direction.ASC;
                // Spring's ?sort=name,desc arrives as one value; ?sort=name&sort=desc as two.
                if (property.contains(",")) {
                    String[] parts = property.split(",", 2);
                    property = parts[0].strip();
                    direction = direction(parts[1]);
                } else if (i + 1 < sort.size() && isDirection(sort.get(i + 1))) {
                    direction = direction(sort.get(++i));
                }
                if (!property.isEmpty()) {
                    orders.add(new Sort.Order(direction, property));
                }
            }
        }
        return PageRequest.of(page, size, Sort.by(orders));
    }

    private static boolean isDirection(String value) {
        return value.strip().equalsIgnoreCase("asc") || value.strip().equalsIgnoreCase("desc");
    }

    private static Sort.Direction direction(String value) {
        if (!isDirection(value)) {
            throw new DomainException(CommonErrorCode.VALIDATION_FAILED, "Sort direction must be asc or desc");
        }
        return Sort.Direction.fromString(value.strip());
    }
}
