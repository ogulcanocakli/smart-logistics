package com.smartlogistics.inventory.infrastructure.persistence;

import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.inventory.domain.model.StockMovement;
import com.smartlogistics.inventory.domain.repository.PageQuery;
import com.smartlogistics.inventory.domain.repository.PageResult;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcStockMovementRepository implements StockMovementRepository {

    private static final String COLUMNS = "id, warehouse_id, product_id, movement_type, quantity, on_hand_delta, "
            + "reserved_delta, reference_id, reason, idempotency_key, created_at";

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "created_at");

    private static final RowMapper<StockMovement> MAPPER = (rs, i) -> new StockMovement(
            rs.getObject("id", UUID.class), rs.getObject("warehouse_id", UUID.class),
            rs.getObject("product_id", UUID.class), MovementType.valueOf(rs.getString("movement_type")),
            rs.getBigDecimal("quantity"), rs.getBigDecimal("on_hand_delta"), rs.getBigDecimal("reserved_delta"),
            rs.getObject("reference_id", UUID.class), rs.getString("reason"), rs.getString("idempotency_key"),
            JdbcSupport.instant(rs, "created_at"));

    private final JdbcClient jdbc;

    JdbcStockMovementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(StockMovement m) {
        jdbc.sql("""
                        INSERT INTO stock_movements (id, warehouse_id, product_id, movement_type, quantity,
                                                     on_hand_delta, reserved_delta, reference_id, reason,
                                                     idempotency_key, created_at)
                        VALUES (:id, :warehouseId, :productId, :type, :quantity, :onHandDelta, :reservedDelta,
                                :referenceId, :reason, :idempotencyKey, :createdAt)
                        """)
                .param("id", m.id()).param("warehouseId", m.warehouseId()).param("productId", m.productId())
                .param("type", m.type().name()).param("quantity", m.quantity())
                .param("onHandDelta", m.onHandDelta()).param("reservedDelta", m.reservedDelta())
                .param("referenceId", m.referenceId(), java.sql.Types.OTHER)
                .param("reason", m.reason(), java.sql.Types.VARCHAR)
                .param("idempotencyKey", m.idempotencyKey(), java.sql.Types.VARCHAR)
                .param("createdAt", JdbcSupport.ts(m.createdAt()))
                .update();
    }

    @Override
    public Optional<StockMovement> findByIdempotencyKey(String key) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stock_movements WHERE idempotency_key = :key")
                .param("key", key).query(MAPPER).optional();
    }

    @Override
    public PageResult<StockMovement> search(UUID warehouseId, UUID productId, UUID referenceId, PageQuery pq) {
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
        if (referenceId != null) {
            where.append(" AND reference_id = :referenceId");
            params.put("referenceId", referenceId);
        }
        long total = jdbc.sql("SELECT count(*) FROM stock_movements" + where).params(params)
                .query(Long.class).single();
        List<StockMovement> content = jdbc.sql("SELECT " + COLUMNS + " FROM stock_movements" + where
                        + " ORDER BY " + JdbcSupport.orderBy(pq, SORTABLE, "created_at", true)
                        + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(MAPPER).list();
        return JdbcSupport.page(content, pq, total);
    }

    @Override
    public LedgerTotals totals(UUID warehouseId, UUID productId) {
        return jdbc.sql("""
                        SELECT COALESCE(SUM(on_hand_delta), 0) AS on_hand, COALESCE(SUM(reserved_delta), 0) AS reserved
                          FROM stock_movements WHERE warehouse_id = :w AND product_id = :p
                        """)
                .param("w", warehouseId).param("p", productId)
                .query((rs, i) -> new LedgerTotals(rs.getBigDecimal("on_hand"), rs.getBigDecimal("reserved")))
                .single();
    }
}
