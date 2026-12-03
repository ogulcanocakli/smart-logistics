package com.smartlogistics.product.domain.repository;

/** Framework'ten bagimsiz sayfalama istegi. */
public record PageQuery(int page, int size, String sortBy, boolean descending) {

    public PageQuery {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1 || size > 200) {
            throw new IllegalArgumentException("size must be between 1 and 200");
        }
    }
}
