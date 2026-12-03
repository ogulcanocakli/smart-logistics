package com.smartlogistics.inventory.infrastructure.persistence;

import com.smartlogistics.inventory.domain.model.ReservationStatus;
import com.smartlogistics.inventory.domain.model.StockReservation;
import com.smartlogistics.inventory.domain.repository.StockReservationRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcStockReservationRepository implements StockReservationRepository {

    private static final String COLUMNS =
            "id, order_id, warehouse_id, product_id, quantity, status, created_at, updated_at";

    private static final RowMapper<StockReservation> MAPPER = (rs, i) -> new StockReservation(
            rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
            rs.getObject("warehouse_id", UUID.class), rs.getObject("product_id", UUID.class),
            rs.getBigDecimal("quantity"), ReservationStatus.valueOf(rs.getString("status")),
            JdbcSupport.instant(rs, "created_at"), JdbcSupport.instant(rs, "updated_at"));

    private final JdbcClient jdbc;

    JdbcStockReservationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(StockReservation r) {
        jdbc.sql("""
                        INSERT INTO stock_reservations (id, order_id, warehouse_id, product_id, quantity, status,
                                                        version, created_at, updated_at)
                        VALUES (:id, :orderId, :warehouseId, :productId, :quantity, :status, 0, :createdAt, :updatedAt)
                        """)
                .param("id", r.id()).param("orderId", r.orderId()).param("warehouseId", r.warehouseId())
                .param("productId", r.productId()).param("quantity", r.quantity()).param("status", r.status().name())
                .param("createdAt", JdbcSupport.ts(r.createdAt())).param("updatedAt", JdbcSupport.ts(r.updatedAt()))
                .update();
    }

    @Override
    public Optional<StockReservation> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stock_reservations WHERE id = :id")
                .param("id", id).query(MAPPER).optional();
    }

    @Override
    public List<StockReservation> findByOrderId(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stock_reservations WHERE order_id = :orderId ORDER BY product_id")
                .param("orderId", orderId).query(MAPPER).list();
    }

    @Override
    public List<StockReservation> findByOrderIdAndWarehouseId(UUID orderId, UUID warehouseId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stock_reservations "
                        + "WHERE order_id = :orderId AND warehouse_id = :warehouseId ORDER BY product_id")
                .param("orderId", orderId).param("warehouseId", warehouseId).query(MAPPER).list();
    }

    @Override
    public boolean markReleased(UUID id, Instant now) {
        return jdbc.sql("""
                        UPDATE stock_reservations SET status = 'RELEASED', version = version + 1, updated_at = :now
                         WHERE id = :id AND status = 'ACTIVE'
                        """)
                .param("now", JdbcSupport.ts(now)).param("id", id)
                .update() == 1;
    }
}
