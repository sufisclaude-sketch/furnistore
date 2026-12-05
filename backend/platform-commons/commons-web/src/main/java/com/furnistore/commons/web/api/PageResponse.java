package com.furnistore.commons.web.api;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/** One page of a list (CLAUDE.md API: {@code page}, {@code size} up to 200, {@code sort}). */
@Schema(name = "Page", description = "One page of results")
public record PageResponse<T>(
        @Schema(description = "Items on this page") List<T> items,
        @Schema(description = "Zero-based page number", example = "0") int page,
        @Schema(description = "Requested page size", example = "50") int size,
        @Schema(description = "Items across all pages", example = "137") long totalElements,
        @Schema(description = "Number of pages", example = "3") int totalPages) {

    public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
