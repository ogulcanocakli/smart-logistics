package com.smartlogistics.inventory.infrastructure.persistence;

import com.smartlogistics.inventory.domain.repository.PageQuery;
import com.smartlogistics.inventory.domain.repository.PageResult;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

final class JdbcSupport {

    private JdbcSupport() {
    }

    static OffsetDateTime ts(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    /** Siralama kolonu yalnizca beyaz listeden secilir (SQL injection onlemi); esitlikte id ile deterministik sirala. */
    static String orderBy(PageQuery pq, Map<String, String> allowed, String defaultColumn, boolean defaultDescending) {
        String column = allowed.get(pq.sortBy());
        boolean desc = column == null ? defaultDescending : pq.descending();
        return (column == null ? defaultColumn : column) + (desc ? " DESC" : " ASC") + ", id";
    }

    static <T> PageResult<T> page(List<T> content, PageQuery pq, long total) {
        int totalPages = (int) Math.ceil(total / (double) pq.size());
        return new PageResult<>(content, pq.page(), pq.size(), total, totalPages);
    }
}
