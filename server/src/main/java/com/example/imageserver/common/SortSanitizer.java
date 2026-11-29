package com.example.imageserver.common;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

/**
 * Only allows sorting on fields we explicitly support (prevents 500 errors
 * on unknown fields) and sorts text fields case-insensitively, so that
 * "alphabetical" really is alphabetical.
 */
public final class SortSanitizer {

    private SortSanitizer() {
    }

    public static Pageable sanitize(Pageable pageable, Set<String> allowed, Set<String> textFields, Sort fallback) {
        Sort sort = pageable.getSort();
        if (sort.isUnsorted()) {
            sort = fallback;
        }
        for (Sort.Order order : sort) {
            if (!allowed.contains(order.getProperty())) {
                throw new BadRequestException("Cannot sort by '" + order.getProperty()
                        + "'. Allowed: " + String.join(", ", allowed));
            }
        }
        Sort cleaned = Sort.by(sort.stream()
                .map(o -> textFields.contains(o.getProperty()) ? o.ignoreCase() : o)
                .toList());
        // tie-breaker on id for stable pagination
        if (cleaned.getOrderFor("id") == null) {
            cleaned = cleaned.and(Sort.by("id"));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), cleaned);
    }
}
