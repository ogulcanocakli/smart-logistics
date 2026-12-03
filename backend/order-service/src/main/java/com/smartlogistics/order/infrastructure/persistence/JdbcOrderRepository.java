package com.smartlogistics.order.infrastructure.persistence;

import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderItem;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.StatusChange;
import com.smartlogistics.order.domain.repository.OrderRepository;
import com.smartlogistics.order.domain.repository.PageQuery;
import com.smartlogistics.order.domain.repository.PageResult;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
class JdbcOrderRepository implements OrderRepository {

    private static final String ORDER_COLUMNS = "id, order_number, store_id, warehouse_id, status, failure_reason, "
            + "cancellation_reason, shipment_id, idempotency_key, request_fingerprint, created_at, updated_at, version";

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "created_at", "updatedAt", "updated_at",
            "orderNumber", "order_number", "status", "status");

    private final JdbcClient jdbc;

    JdbcOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Siparis satiri; kalemler ve gecmis ayri yuklenir. */
    private record Row(UUID id, String orderNumber, UUID storeId, UUID warehouseId, OrderStatus status,
                       String failureReason, String cancellationReason, UUID shipmentId, String idempotencyKey,
                       String fingerprint,
                       Instant createdAt, Instant updatedAt, long version) {

        static Row map(ResultSet rs, int i) throws SQLException {
            return new Row(rs.getObject("id", UUID.class), rs.getString("order_number"),
                    rs.getObject("store_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                    OrderStatus.valueOf(rs.getString("status")), rs.getString("failure_reason"),
                    rs.getString("cancellation_reason"), rs.getObject("shipment_id", UUID.class),
                    rs.getString("idempotency_key"),
                    rs.getString("request_fingerprint"), JdbcSupport.instant(rs, "created_at"),
                    JdbcSupport.instant(rs, "updated_at"), rs.getLong("version"));
        }

        Order toOrder(List<OrderItem> items, List<StatusChange> history) {
            return Order.restore(id, orderNumber, storeId, warehouseId, status, failureReason, cancellationReason,
                    shipmentId, idempotencyKey, fingerprint, items, createdAt, updatedAt, version, history);
        }
    }

    @Override
    public void insert(Order o) {
        jdbc.sql("""
                        INSERT INTO orders (id, order_number, store_id, warehouse_id, status, failure_reason,
                                            cancellation_reason, idempotency_key, request_fingerprint, created_at,
                                            updated_at, version)
                        VALUES (:id, :number, :storeId, :warehouseId, :status, :failureReason, :cancellationReason,
                                :idempotencyKey, :fingerprint, :createdAt, :updatedAt, 0)
                        """)
                .param("id", o.getId()).param("number", o.getOrderNumber()).param("storeId", o.getStoreId())
                .param("warehouseId", o.getWarehouseId()).param("status", o.getStatus().name())
                .param("failureReason", o.getFailureReason(), Types.VARCHAR)
                .param("cancellationReason", o.getCancellationReason(), Types.VARCHAR)
                .param("idempotencyKey", o.getIdempotencyKey(), Types.VARCHAR)
                .param("fingerprint", o.getRequestFingerprint(), Types.VARCHAR)
                .param("createdAt", JdbcSupport.ts(o.getCreatedAt())).param("updatedAt", JdbcSupport.ts(o.getUpdatedAt()))
                .update();
        for (OrderItem item : o.getItems()) {
            jdbc.sql("""
                            INSERT INTO order_items (id, order_id, product_id, quantity, unit)
                            VALUES (:id, :orderId, :productId, :quantity, :unit)
                            """)
                    .param("id", UUID.randomUUID()).param("orderId", o.getId()).param("productId", item.productId())
                    .param("quantity", item.quantity()).param("unit", item.unit()).update();
        }
        insertHistory(o);
        o.markPersisted(0);
    }

    @Override
    public void update(Order o) {
        int rows = jdbc.sql("""
                        UPDATE orders SET status = :status, failure_reason = :failureReason,
                                          cancellation_reason = :cancellationReason, shipment_id = :shipmentId,
                                          updated_at = :updatedAt, version = version + 1
                         WHERE id = :id AND version = :version
                        """)
                .param("status", o.getStatus().name())
                .param("failureReason", o.getFailureReason(), Types.VARCHAR)
                .param("cancellationReason", o.getCancellationReason(), Types.VARCHAR)
                .param("shipmentId", o.getShipmentId(), Types.OTHER)
                .param("updatedAt", JdbcSupport.ts(o.getUpdatedAt())).param("id", o.getId())
                .param("version", o.getVersion()).update();
        if (rows == 0) {
            throw new OptimisticLockingFailureException("Order " + o.getId() + " was modified concurrently");
        }
        insertHistory(o);
        o.markPersisted(o.getVersion() + 1);
    }

    private void insertHistory(Order o) {
        for (StatusChange c : o.unsavedHistory()) {
            jdbc.sql("""
                            INSERT INTO order_status_history (order_id, from_status, to_status, actor, reason, occurred_at)
                            VALUES (:orderId, :from, :to, :actor, :reason, :occurredAt)
                            """)
                    .param("orderId", o.getId()).param("from", c.from() == null ? null : c.from().name(), Types.VARCHAR)
                    .param("to", c.to().name()).param("actor", c.actor())
                    .param("reason", c.reason(), Types.VARCHAR).param("occurredAt", JdbcSupport.ts(c.occurredAt()))
                    .update();
        }
    }

    @Override
    public Optional<Order> findById(UUID id) {
        return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders WHERE id = :id").param("id", id)
                .query(Row::map).optional().map(this::hydrate);
    }

    @Override
    public Optional<Order> findByIdempotencyKey(String key) {
        return jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders WHERE idempotency_key = :key").param("key", key)
                .query(Row::map).optional().map(this::hydrate);
    }

    private Order hydrate(Row row) {
        return row.toOrder(loadItems(List.of(row.id())).getOrDefault(row.id(), List.of()), loadHistory(row.id()));
    }

    private Map<UUID, List<OrderItem>> loadItems(List<UUID> orderIds) {
        Map<UUID, List<OrderItem>> byOrder = new HashMap<>();
        if (orderIds.isEmpty()) {
            return byOrder;
        }
        jdbc.sql("SELECT order_id, product_id, quantity, unit FROM order_items WHERE order_id IN (:ids) "
                        + "ORDER BY product_id")
                .param("ids", orderIds)
                .query((rs, i) -> Map.entry(rs.getObject("order_id", UUID.class),
                        new OrderItem(rs.getObject("product_id", UUID.class), rs.getBigDecimal("quantity"),
                                rs.getString("unit"))))
                .list()
                .forEach(e -> byOrder.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return byOrder;
    }

    private List<StatusChange> loadHistory(UUID orderId) {
        return jdbc.sql("SELECT from_status, to_status, actor, reason, occurred_at FROM order_status_history "
                        + "WHERE order_id = :id ORDER BY seq")
                .param("id", orderId)
                .query((rs, i) -> new StatusChange(
                        rs.getString("from_status") == null ? null : OrderStatus.valueOf(rs.getString("from_status")),
                        OrderStatus.valueOf(rs.getString("to_status")), rs.getString("actor"),
                        rs.getString("reason"), JdbcSupport.instant(rs, "occurred_at")))
                .list();
    }

    @Override
    public PageResult<Order> search(OrderStatus status, UUID storeId, PageQuery pq) {
        // Opsiyonel filtreler yalnizca verildiginde SQL'e eklenir (null parametre tip cikarimi sorunlarindan kacinir).
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (status != null) {
            where.append(" AND status = :status");
            params.put("status", status.name());
        }
        if (storeId != null) {
            where.append(" AND store_id = :storeId");
            params.put("storeId", storeId);
        }
        long total = jdbc.sql("SELECT count(*) FROM orders" + where).params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + ORDER_COLUMNS + " FROM orders" + where + " ORDER BY "
                        + JdbcSupport.orderBy(pq, SORTABLE, "created_at", true) + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(Row::map).list();
        Map<UUID, List<OrderItem>> items = loadItems(rows.stream().map(Row::id).collect(Collectors.toList()));
        List<Order> orders = rows.stream()
                .map(r -> r.toOrder(items.getOrDefault(r.id(), List.of()), List.of())).toList();
        return JdbcSupport.page(orders, pq, total);
    }

    @Override
    public String nextOrderNumber(Instant now) {
        long next = jdbc.sql("SELECT nextval('order_number_seq')").query(Long.class).single();
        return String.format("ORD-%1$tY%1$tm%1$td-%2$06d", now.atOffset(ZoneOffset.UTC), next);
    }
}
