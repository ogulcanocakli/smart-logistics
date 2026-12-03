package com.smartlogistics.inventory.infrastructure.persistence;

import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.repository.PageQuery;
import com.smartlogistics.inventory.domain.repository.PageResult;
import com.smartlogistics.inventory.domain.repository.StockRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcStockRepository implements StockRepository {

    private static final String COLUMNS =
            "id, warehouse_id, product_id, on_hand_quantity, reserved_quantity, version, created_at, updated_at";

    private static final Map<String, String> SORTABLE = Map.of(
            "updatedAt", "updated_at", "createdAt", "created_at",
            "onHand", "on_hand_quantity", "reserved", "reserved_quantity");

    private static final RowMapper<StockItem> MAPPER = (rs, i) -> new StockItem(
            rs.getObject("id", UUID.class), rs.getObject("warehouse_id", UUID.class),
            rs.getObject("product_id", UUID.class), rs.getBigDecimal("on_hand_quantity"),
            rs.getBigDecimal("reserved_quantity"), rs.getLong("version"),
            JdbcSupport.instant(rs, "created_at"), JdbcSupport.instant(rs, "updated_at"));

    private final JdbcClient jdbc;

    JdbcStockRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void ensureExists(UUID warehouseId, UUID productId, Instant now) {
        jdbc.sql("""
                        INSERT INTO stock_items (id, warehouse_id, product_id, on_hand_quantity, reserved_quantity,
                                                 version, created_at, updated_at)
                        VALUES (:id, :warehouseId, :productId, 0, 0, 0, :now, :now)
                        ON CONFLICT (warehouse_id, product_id) DO NOTHING
                        """)
                .param("id", UUID.randomUUID()).param("warehouseId", warehouseId).param("productId", productId)
                .param("now", JdbcSupport.ts(now))
                .update();
    }

    @Override
    public Optional<StockItem> applyOnHandDelta(UUID warehouseId, UUID productId, BigDecimal delta, Instant now) {
        return jdbc.sql("""
                        UPDATE stock_items
                           SET on_hand_quantity = on_hand_quantity + :delta, version = version + 1, updated_at = :now
                         WHERE warehouse_id = :warehouseId AND product_id = :productId
                           AND on_hand_quantity + :delta >= reserved_quantity
                        RETURNING\s""" + COLUMNS)
                .param("delta", delta).param("now", JdbcSupport.ts(now))
                .param("warehouseId", warehouseId).param("productId", productId)
                .query(MAPPER).optional();
    }

    @Override
    public Optional<StockItem> reserve(UUID warehouseId, UUID productId, BigDecimal quantity, Instant now) {
        return jdbc.sql("""
                        UPDATE stock_items
                           SET reserved_quantity = reserved_quantity + :quantity, version = version + 1, updated_at = :now
                         WHERE warehouse_id = :warehouseId AND product_id = :productId
                           AND on_hand_quantity - reserved_quantity >= :quantity
                        RETURNING\s""" + COLUMNS)
                .param("quantity", quantity).param("now", JdbcSupport.ts(now))
                .param("warehouseId", warehouseId).param("productId", productId)
                .query(MAPPER).optional();
    }

    @Override
    public Optional<StockItem> releaseReserved(UUID warehouseId, UUID productId, BigDecimal quantity, Instant now) {
        return jdbc.sql("""
                        UPDATE stock_items
                           SET reserved_quantity = reserved_quantity - :quantity, version = version + 1, updated_at = :now
                         WHERE warehouse_id = :warehouseId AND product_id = :productId
                           AND reserved_quantity >= :quantity
                        RETURNING\s""" + COLUMNS)
                .param("quantity", quantity).param("now", JdbcSupport.ts(now))
                .param("warehouseId", warehouseId).param("productId", productId)
                .query(MAPPER).optional();
    }

    @Override
    public Optional<StockItem> find(UUID warehouseId, UUID productId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stock_items WHERE warehouse_id = :w AND product_id = :p")
                .param("w", warehouseId).param("p", productId)
                .query(MAPPER).optional();
    }

    @Override
    public PageResult<StockItem> search(UUID warehouseId, UUID productId, PageQuery pq) {
        // Opsiyonel filtreler SQL'e yalnizca verildiginde eklenir (null parametre tip cikarimi sorunlarindan kacinir).
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (warehouseId != null) {
            where.append(" AND warehouse_id = :warehouseId");
            params.put("warehouseId", warehouseId);
        }
        if (productId != null) {
            where.append(" AND product_id = :productId");
            params.put("productId", productId);
        }
        long total = jdbc.sql("SELECT count(*) FROM stock_items" + where).params(params)
                .query(Long.class).single();
        List<StockItem> content = jdbc.sql("SELECT " + COLUMNS + " FROM stock_items" + where
                        + " ORDER BY " + JdbcSupport.orderBy(pq, SORTABLE, "updated_at", true)
                        + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(MAPPER).list();
        return JdbcSupport.page(content, pq, total);
    }
}
