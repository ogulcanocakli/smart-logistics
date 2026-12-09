package com.smartlogistics.reporting.infrastructure.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Read model YAZMA tarafi. Her guncelleme sirasiz ve tekrar gelse de ayni sonuca varir:
 * durum yalnizca daha yuksek dereceye ilerler, zaman damgalari ilk degeri korur, eksik (null) alan mevcut degeri silmez,
 * stok DELTA olarak toplanir (toplama sirayi onemsemez; tekrar teslimi inbox eler).
 */
@Repository
public class ReadModelRepository {

    /** Siparis olgusu guncellemesi; null alanlar "bu olay bunu bilmiyor" demektir. */
    public record OrderUpsert(UUID orderId, String orderNumber, UUID storeId, UUID warehouseId, String status, int rank,
                              Integer itemCount, BigDecimal totalQuantity, String reason, Instant createdAt,
                              Instant confirmedAt, Instant readyAt, Instant shippedAt, Instant deliveredAt,
                              Instant terminatedAt, Instant eventAt) {
    }

    public record ShipmentUpsert(UUID shipmentId, UUID orderId, String shipmentNumber, UUID warehouseId, UUID storeId,
                                 String status, int rank, String carrier, Integer packageCount, Instant createdAt,
                                 Instant readyAt, Instant dispatchedAt, Instant deliveredAt, Instant cancelledAt,
                                 Instant eventAt) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    public ReadModelRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private static OffsetDateTime ts(Instant i) {
        return i == null ? null : i.atOffset(ZoneOffset.UTC);
    }

    public void upsertOrder(OrderUpsert o) {
        jdbc.sql("""
                INSERT INTO order_facts (order_id, order_number, store_id, warehouse_id, status, status_rank, item_count,
                    total_quantity, failure_reason, created_at, confirmed_at, ready_at, shipped_at, delivered_at,
                    terminated_at, event_at)
                VALUES (:id, :number, :store, :wh, :status, :rank, :items, :qty, :reason, :created, :confirmed, :ready,
                    :shipped, :delivered, :terminated, :eventAt)
                ON CONFLICT (order_id) DO UPDATE SET
                    order_number   = COALESCE(EXCLUDED.order_number, order_facts.order_number),
                    store_id       = COALESCE(EXCLUDED.store_id, order_facts.store_id),
                    warehouse_id   = COALESCE(EXCLUDED.warehouse_id, order_facts.warehouse_id),
                    status         = CASE WHEN EXCLUDED.status_rank > order_facts.status_rank
                                          THEN EXCLUDED.status ELSE order_facts.status END,
                    status_rank    = GREATEST(EXCLUDED.status_rank, order_facts.status_rank),
                    item_count     = COALESCE(EXCLUDED.item_count, order_facts.item_count),
                    total_quantity = COALESCE(EXCLUDED.total_quantity, order_facts.total_quantity),
                    failure_reason = COALESCE(EXCLUDED.failure_reason, order_facts.failure_reason),
                    created_at     = COALESCE(order_facts.created_at, EXCLUDED.created_at),
                    confirmed_at   = COALESCE(order_facts.confirmed_at, EXCLUDED.confirmed_at),
                    ready_at       = COALESCE(order_facts.ready_at, EXCLUDED.ready_at),
                    shipped_at     = COALESCE(order_facts.shipped_at, EXCLUDED.shipped_at),
                    delivered_at   = COALESCE(order_facts.delivered_at, EXCLUDED.delivered_at),
                    terminated_at  = COALESCE(order_facts.terminated_at, EXCLUDED.terminated_at),
                    event_at       = GREATEST(order_facts.event_at, EXCLUDED.event_at)
                """)
                .param("id", o.orderId()).param("number", o.orderNumber(), Types.VARCHAR)
                .param("store", o.storeId(), Types.OTHER).param("wh", o.warehouseId(), Types.OTHER)
                .param("status", o.status()).param("rank", o.rank()).param("items", o.itemCount(), Types.INTEGER)
                .param("qty", o.totalQuantity(), Types.NUMERIC).param("reason", o.reason(), Types.VARCHAR)
                .param("created", ts(o.createdAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("confirmed", ts(o.confirmedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ready", ts(o.readyAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("shipped", ts(o.shippedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("delivered", ts(o.deliveredAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("terminated", ts(o.terminatedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("eventAt", ts(o.eventAt())).update();
    }

    public void upsertShipment(ShipmentUpsert s) {
        jdbc.sql("""
                INSERT INTO shipment_facts (shipment_id, order_id, shipment_number, warehouse_id, store_id, status,
                    status_rank, carrier, package_count, created_at, ready_at, dispatched_at, delivered_at, cancelled_at,
                    event_at)
                VALUES (:id, :order, :number, :wh, :store, :status, :rank, :carrier, :packages, :created, :ready,
                    :dispatched, :delivered, :cancelled, :eventAt)
                ON CONFLICT (shipment_id) DO UPDATE SET
                    order_id        = COALESCE(EXCLUDED.order_id, shipment_facts.order_id),
                    shipment_number = COALESCE(EXCLUDED.shipment_number, shipment_facts.shipment_number),
                    warehouse_id    = COALESCE(EXCLUDED.warehouse_id, shipment_facts.warehouse_id),
                    store_id        = COALESCE(EXCLUDED.store_id, shipment_facts.store_id),
                    status          = CASE WHEN EXCLUDED.status_rank > shipment_facts.status_rank
                                           THEN EXCLUDED.status ELSE shipment_facts.status END,
                    status_rank     = GREATEST(EXCLUDED.status_rank, shipment_facts.status_rank),
                    carrier         = COALESCE(EXCLUDED.carrier, shipment_facts.carrier),
                    package_count   = COALESCE(EXCLUDED.package_count, shipment_facts.package_count),
                    created_at      = COALESCE(shipment_facts.created_at, EXCLUDED.created_at),
                    ready_at        = COALESCE(shipment_facts.ready_at, EXCLUDED.ready_at),
                    dispatched_at   = COALESCE(shipment_facts.dispatched_at, EXCLUDED.dispatched_at),
                    delivered_at    = COALESCE(shipment_facts.delivered_at, EXCLUDED.delivered_at),
                    cancelled_at    = COALESCE(shipment_facts.cancelled_at, EXCLUDED.cancelled_at),
                    event_at        = GREATEST(shipment_facts.event_at, EXCLUDED.event_at)
                """)
                .param("id", s.shipmentId()).param("order", s.orderId(), Types.OTHER)
                .param("number", s.shipmentNumber(), Types.VARCHAR).param("wh", s.warehouseId(), Types.OTHER)
                .param("store", s.storeId(), Types.OTHER).param("status", s.status()).param("rank", s.rank())
                .param("carrier", s.carrier(), Types.VARCHAR).param("packages", s.packageCount(), Types.INTEGER)
                .param("created", ts(s.createdAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("ready", ts(s.readyAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("dispatched", ts(s.dispatchedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("delivered", ts(s.deliveredAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("cancelled", ts(s.cancelledAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("eventAt", ts(s.eventAt())).update();
    }

    /** Stok DELTA'si (toplama sirayi onemsemez). */
    public void addStock(UUID warehouseId, UUID productId, BigDecimal onHandDelta, BigDecimal reservedDelta, Instant at) {
        jdbc.sql("""
                INSERT INTO stock_levels (warehouse_id, product_id, on_hand, reserved, event_at)
                VALUES (:wh, :product, :onHand, :reserved, :at)
                ON CONFLICT (warehouse_id, product_id) DO UPDATE SET
                    on_hand  = stock_levels.on_hand + EXCLUDED.on_hand,
                    reserved = stock_levels.reserved + EXCLUDED.reserved,
                    event_at = GREATEST(stock_levels.event_at, EXCLUDED.event_at)
                """)
                .param("wh", warehouseId).param("product", productId).param("onHand", onHandDelta)
                .param("reserved", reservedDelta).param("at", ts(at)).update();
    }

    /** Depo tam goruntusu: en yeni olay kazanir, eski olay etkisizdir. */
    public void upsertWarehouse(UUID id, String code, String name, String city, String country, String status, Instant at) {
        jdbc.sql("""
                INSERT INTO warehouse_refs (warehouse_id, code, name, city, country, status, event_at)
                VALUES (:id, :code, :name, :city, :country, :status, :at)
                ON CONFLICT (warehouse_id) DO UPDATE SET
                    code = EXCLUDED.code, name = EXCLUDED.name, city = EXCLUDED.city, country = EXCLUDED.country,
                    status = EXCLUDED.status, event_at = EXCLUDED.event_at
                WHERE EXCLUDED.event_at >= warehouse_refs.event_at
                """)
                .param("id", id).param("code", code, Types.VARCHAR).param("name", name, Types.VARCHAR)
                .param("city", city, Types.VARCHAR).param("country", country, Types.VARCHAR)
                .param("status", status, Types.VARCHAR).param("at", ts(at)).update();
    }

    /** Uygulanan en yeni olayin zamani: verinin ne kadar guncel oldugunu gosterir. */
    public void touchCheckpoint(Instant eventAt) {
        jdbc.sql("""
                INSERT INTO projection_checkpoint (name, last_event_at, updated_at) VALUES ('projection', :at, :now)
                ON CONFLICT (name) DO UPDATE SET
                    last_event_at = GREATEST(projection_checkpoint.last_event_at, EXCLUDED.last_event_at),
                    updated_at = EXCLUDED.updated_at
                """).param("at", ts(eventAt)).param("now", ts(Instant.now(clock))).update();
    }

    /** Yeniden olusturma oncesi: read model'i ve bu projection'in inbox kayitlarini temizler. */
    public void clearAll(String inboxConsumerPrefix) {
        jdbc.sql("TRUNCATE order_facts, shipment_facts, stock_levels, warehouse_refs, projection_checkpoint").update();
        jdbc.sql("DELETE FROM processed_events WHERE consumer LIKE :prefix").param("prefix", inboxConsumerPrefix + "%")
                .update();
    }
}
