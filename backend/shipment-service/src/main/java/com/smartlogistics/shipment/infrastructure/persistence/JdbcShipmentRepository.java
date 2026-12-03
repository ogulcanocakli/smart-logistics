package com.smartlogistics.shipment.infrastructure.persistence;

import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentItem;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.model.StatusChange;
import com.smartlogistics.shipment.domain.repository.PageQuery;
import com.smartlogistics.shipment.domain.repository.PageResult;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
class JdbcShipmentRepository implements ShipmentRepository {

    private static final String COLUMNS = "id, shipment_number, order_id, order_number, warehouse_id, store_id, "
            + "destination_name, destination_city, status, carrier, vehicle_plate, driver_name, package_count, "
            + "dispatched_at, delivered_at, received_by, cancellation_reason, created_at, updated_at, version";

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "created_at", "updatedAt", "updated_at",
            "shipmentNumber", "shipment_number", "status", "status");

    private final JdbcClient jdbc;

    JdbcShipmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(UUID id, String number, UUID orderId, String orderNumber, UUID warehouseId, UUID storeId,
                       String destinationName, String destinationCity, ShipmentStatus status, String carrier,
                       String plate, String driver, Integer packageCount, Instant dispatchedAt, Instant deliveredAt,
                       String receivedBy, String cancellationReason, Instant createdAt, Instant updatedAt,
                       long version) {

        static Row map(ResultSet rs, int i) throws SQLException {
            OffsetDateTime dispatched = rs.getObject("dispatched_at", OffsetDateTime.class);
            OffsetDateTime delivered = rs.getObject("delivered_at", OffsetDateTime.class);
            int pkg = rs.getInt("package_count");
            return new Row(rs.getObject("id", UUID.class), rs.getString("shipment_number"),
                    rs.getObject("order_id", UUID.class), rs.getString("order_number"),
                    rs.getObject("warehouse_id", UUID.class), rs.getObject("store_id", UUID.class),
                    rs.getString("destination_name"), rs.getString("destination_city"),
                    ShipmentStatus.valueOf(rs.getString("status")), rs.getString("carrier"),
                    rs.getString("vehicle_plate"), rs.getString("driver_name"), rs.wasNull() ? null : pkg,
                    dispatched == null ? null : dispatched.toInstant(), delivered == null ? null : delivered.toInstant(),
                    rs.getString("received_by"), rs.getString("cancellation_reason"),
                    JdbcSupport.instant(rs, "created_at"), JdbcSupport.instant(rs, "updated_at"), rs.getLong("version"));
        }

        Shipment toShipment(List<ShipmentItem> items, List<StatusChange> history) {
            return Shipment.restore(id, number, orderId, orderNumber, warehouseId, storeId, destinationName,
                    destinationCity, status, carrier, plate, driver, packageCount, dispatchedAt, deliveredAt,
                    receivedBy, cancellationReason, items, createdAt, updatedAt, version, history);
        }
    }

    private static OffsetDateTime ts(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    @Override
    public void insert(Shipment s) {
        jdbc.sql("""
                        INSERT INTO shipments (id, shipment_number, order_id, order_number, warehouse_id, store_id,
                                               destination_name, destination_city, status, created_at, updated_at,
                                               version)
                        VALUES (:id, :number, :orderId, :orderNumber, :warehouseId, :storeId, :destName, :destCity,
                                :status, :createdAt, :updatedAt, 0)
                        """)
                .param("id", s.getId()).param("number", s.getShipmentNumber()).param("orderId", s.getOrderId())
                .param("orderNumber", s.getOrderNumber()).param("warehouseId", s.getWarehouseId())
                .param("storeId", s.getStoreId(), Types.OTHER).param("destName", s.getDestinationName(), Types.VARCHAR)
                .param("destCity", s.getDestinationCity(), Types.VARCHAR).param("status", s.getStatus().name())
                .param("createdAt", ts(s.getCreatedAt())).param("updatedAt", ts(s.getUpdatedAt())).update();
        for (ShipmentItem item : s.getItems()) {
            jdbc.sql("""
                            INSERT INTO shipment_items (id, shipment_id, product_id, quantity, unit)
                            VALUES (:id, :shipmentId, :productId, :quantity, :unit)
                            """)
                    .param("id", UUID.randomUUID()).param("shipmentId", s.getId())
                    .param("productId", item.productId()).param("quantity", item.quantity())
                    .param("unit", item.unit()).update();
        }
        insertHistory(s);
        s.markPersisted(0);
    }

    @Override
    public void update(Shipment s) {
        int rows = jdbc.sql("""
                        UPDATE shipments SET status = :status, carrier = :carrier, vehicle_plate = :plate,
                                             driver_name = :driver, package_count = :packageCount,
                                             dispatched_at = :dispatchedAt, delivered_at = :deliveredAt,
                                             received_by = :receivedBy, cancellation_reason = :cancellationReason,
                                             updated_at = :updatedAt, version = version + 1
                         WHERE id = :id AND version = :version
                        """)
                .param("status", s.getStatus().name()).param("carrier", s.getCarrier(), Types.VARCHAR)
                .param("plate", s.getVehiclePlate(), Types.VARCHAR).param("driver", s.getDriverName(), Types.VARCHAR)
                .param("packageCount", s.getPackageCount(), Types.INTEGER)
                .param("dispatchedAt", ts(s.getDispatchedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("deliveredAt", ts(s.getDeliveredAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("receivedBy", s.getReceivedBy(), Types.VARCHAR)
                .param("cancellationReason", s.getCancellationReason(), Types.VARCHAR)
                .param("updatedAt", ts(s.getUpdatedAt())).param("id", s.getId()).param("version", s.getVersion())
                .update();
        if (rows == 0) {
            throw new OptimisticLockingFailureException("Shipment " + s.getId() + " was modified concurrently");
        }
        insertHistory(s);
        s.markPersisted(s.getVersion() + 1);
    }

    private void insertHistory(Shipment s) {
        for (StatusChange c : s.unsavedHistory()) {
            jdbc.sql("""
                            INSERT INTO shipment_status_history (shipment_id, from_status, to_status, actor, reason,
                                                                 occurred_at)
                            VALUES (:shipmentId, :from, :to, :actor, :reason, :occurredAt)
                            """)
                    .param("shipmentId", s.getId()).param("from", c.from() == null ? null : c.from().name(), Types.VARCHAR)
                    .param("to", c.to().name()).param("actor", c.actor()).param("reason", c.reason(), Types.VARCHAR)
                    .param("occurredAt", ts(c.occurredAt())).update();
        }
    }

    @Override
    public Optional<Shipment> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipments WHERE id = :id").param("id", id)
                .query(Row::map).optional().map(this::hydrate);
    }

    @Override
    public Optional<Shipment> findByOrderId(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM shipments WHERE order_id = :id").param("id", orderId)
                .query(Row::map).optional().map(this::hydrate);
    }

    private Shipment hydrate(Row row) {
        return row.toShipment(loadItems(List.of(row.id())).getOrDefault(row.id(), List.of()), loadHistory(row.id()));
    }

    private Map<UUID, List<ShipmentItem>> loadItems(List<UUID> ids) {
        Map<UUID, List<ShipmentItem>> byShipment = new HashMap<>();
        if (ids.isEmpty()) {
            return byShipment;
        }
        jdbc.sql("SELECT shipment_id, product_id, quantity, unit FROM shipment_items WHERE shipment_id IN (:ids) "
                        + "ORDER BY product_id")
                .param("ids", ids)
                .query((rs, i) -> Map.entry(rs.getObject("shipment_id", UUID.class),
                        new ShipmentItem(rs.getObject("product_id", UUID.class), rs.getBigDecimal("quantity"),
                                rs.getString("unit"))))
                .list().forEach(e -> byShipment.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return byShipment;
    }

    private List<StatusChange> loadHistory(UUID shipmentId) {
        return jdbc.sql("SELECT from_status, to_status, actor, reason, occurred_at FROM shipment_status_history "
                        + "WHERE shipment_id = :id ORDER BY seq")
                .param("id", shipmentId)
                .query((rs, i) -> new StatusChange(
                        rs.getString("from_status") == null ? null : ShipmentStatus.valueOf(rs.getString("from_status")),
                        ShipmentStatus.valueOf(rs.getString("to_status")), rs.getString("actor"),
                        rs.getString("reason"), JdbcSupport.instant(rs, "occurred_at")))
                .list();
    }

    @Override
    public PageResult<Shipment> search(ShipmentStatus status, UUID orderId, UUID storeId, PageQuery pq) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (status != null) {
            where.append(" AND status = :status");
            params.put("status", status.name());
        }
        if (orderId != null) {
            where.append(" AND order_id = :orderId");
            params.put("orderId", orderId);
        }
        if (storeId != null) {
            where.append(" AND store_id = :storeId");
            params.put("storeId", storeId);
        }
        long total = jdbc.sql("SELECT count(*) FROM shipments" + where).params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM shipments" + where + " ORDER BY "
                        + JdbcSupport.orderBy(pq, SORTABLE, "created_at", true) + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(Row::map).list();
        Map<UUID, List<ShipmentItem>> items = loadItems(rows.stream().map(Row::id).collect(Collectors.toList()));
        List<Shipment> shipments = rows.stream()
                .map(r -> r.toShipment(items.getOrDefault(r.id(), List.of()), List.of())).toList();
        return JdbcSupport.page(shipments, pq, total);
    }

    @Override
    public String nextShipmentNumber(Instant now) {
        long next = jdbc.sql("SELECT nextval('shipment_number_seq')").query(Long.class).single();
        return String.format("SHP-%1$tY%1$tm%1$td-%2$06d", now.atOffset(ZoneOffset.UTC), next);
    }
}
