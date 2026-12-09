package com.smartlogistics.reporting.application.projection;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository.OrderUpsert;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository.ShipmentUpsert;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Olay -> read model esleme tablosu. Handler'lar inbox transaction'i icinde calisir (olay basina bir kez). Durum dereceleri
 * Search ile aynidir (siparis: 1 RESERVING_STOCK, 2 CONFIRMED, 3 CANCELLATION_PENDING, 4 READY_FOR_SHIPMENT, 5 SHIPPED,
 * 6 DELIVERED, 8 CANCELLED, 9 FAILED; sevkiyat: 1 CREATED, 2 READY, 3 DISPATCHED, 4 DELIVERED, 5 CANCELLED).
 */
public final class ReportingHandlers {

    private ReportingHandlers() {
    }

    public static EventHandlers create(ReadModelRepository repo) {
        int v1 = EventTypes.V1;
        return EventHandlers.create()
                // ---- siparisler
                .on(EventTypes.ORDER_CREATED, v1, OrderEvents.OrderCreated.class, e -> {
                    OrderEvents.OrderCreated p = e.payload();
                    List<OrderEvents.OrderItem> items = p.items() == null ? List.of() : p.items();
                    BigDecimal total = items.stream().map(i -> i.quantity() == null ? BigDecimal.ZERO : i.quantity())
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    repo.upsertOrder(new OrderUpsert(p.orderId(), p.orderNumber(), p.storeId(), p.warehouseId(),
                            "RESERVING_STOCK", 1, items.size(), total, null, e.occurredAt(), null, null, null, null, null,
                            e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_CONFIRMED, v1, OrderEvents.OrderConfirmed.class, e -> {
                    OrderEvents.OrderConfirmed p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), p.storeId(), p.warehouseId(), "CONFIRMED", 2,
                            null, null, e.occurredAt(), null, null, null, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_CANCELLATION_REQUESTED, v1, OrderEvents.OrderCancellationRequested.class, e -> {
                    OrderEvents.OrderCancellationRequested p = e.payload();
                    repo.upsertOrder(order(p.orderId(), null, null, p.warehouseId(), "CANCELLATION_PENDING", 3, null,
                            null, null, null, null, null, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_READY_FOR_SHIPMENT, v1, OrderEvents.OrderReadyForShipment.class, e -> {
                    OrderEvents.OrderReadyForShipment p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), null, null, "READY_FOR_SHIPMENT", 4, null, null,
                            null, e.occurredAt(), null, null, null, e.occurredAt()));
                    if (p.shipmentId() != null) {
                        repo.upsertShipment(shipment(p.shipmentId(), p.orderId(), null, null, null, "READY", 2, null, null,
                                null, e.occurredAt(), null, null, null, e.occurredAt()));
                    }
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_SHIPPED, v1, OrderEvents.OrderShipped.class, e -> {
                    OrderEvents.OrderShipped p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), p.storeId(), null, "SHIPPED", 5, null, null, null,
                            null, e.occurredAt(), null, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_DELIVERED, v1, OrderEvents.OrderDelivered.class, e -> {
                    OrderEvents.OrderDelivered p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), p.storeId(), null, "DELIVERED", 6, null, null,
                            null, null, null, e.occurredAt(), null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_CANCELLED, v1, OrderEvents.OrderCancelled.class, e -> {
                    OrderEvents.OrderCancelled p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), p.storeId(), null, "CANCELLED", 8, null,
                            reason(p.reason()), null, null, null, null, e.occurredAt(), e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.ORDER_FAILED, v1, OrderEvents.OrderFailed.class, e -> {
                    OrderEvents.OrderFailed p = e.payload();
                    repo.upsertOrder(order(p.orderId(), p.orderNumber(), p.storeId(), null, "FAILED", 9, null,
                            reason(p.reason()), null, null, null, null, e.occurredAt(), e.occurredAt()));
                    checkpoint(repo, e);
                })
                // ---- sevkiyatlar
                .on(EventTypes.SHIPMENT_CREATED, v1, ShipmentEvents.ShipmentCreated.class, e -> {
                    ShipmentEvents.ShipmentCreated p = e.payload();
                    repo.upsertShipment(shipment(p.shipmentId(), p.orderId(), p.shipmentNumber(), p.warehouseId(),
                            p.storeId(), "CREATED", 1, null, null, e.occurredAt(), null, null, null, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.SHIPMENT_DISPATCHED, v1, ShipmentEvents.ShipmentDispatched.class, e -> {
                    ShipmentEvents.ShipmentDispatched p = e.payload();
                    Instant at = p.dispatchedAt() != null ? p.dispatchedAt() : e.occurredAt();
                    repo.upsertShipment(shipment(p.shipmentId(), p.orderId(), null, null, null, "DISPATCHED", 3,
                            p.carrier(), p.packageCount(), null, null, at, null, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.SHIPMENT_DELIVERED, v1, ShipmentEvents.ShipmentDelivered.class, e -> {
                    ShipmentEvents.ShipmentDelivered p = e.payload();
                    Instant at = p.deliveredAt() != null ? p.deliveredAt() : e.occurredAt();
                    repo.upsertShipment(shipment(p.shipmentId(), p.orderId(), null, null, null, "DELIVERED", 4, null, null,
                            null, null, null, at, null, e.occurredAt()));
                    checkpoint(repo, e);
                })
                .on(EventTypes.SHIPMENT_CANCELLED, v1, ShipmentEvents.ShipmentCancelled.class, e -> {
                    ShipmentEvents.ShipmentCancelled p = e.payload();
                    repo.upsertShipment(shipment(p.shipmentId(), p.orderId(), null, null, null, "CANCELLED", 5, null, null,
                            null, null, null, null, e.occurredAt(), e.occurredAt()));
                    checkpoint(repo, e);
                })
                // ---- stok (DELTA'lar)
                .on(EventTypes.STOCK_ADJUSTED, v1, InventoryEvents.StockAdjusted.class, e -> {
                    InventoryEvents.StockAdjusted p = e.payload();
                    if (p.warehouseId() != null && p.productId() != null && p.onHandDelta() != null) {
                        repo.addStock(p.warehouseId(), p.productId(), p.onHandDelta(), BigDecimal.ZERO, e.occurredAt());
                    }
                    checkpoint(repo, e);
                })
                .on(EventTypes.INVENTORY_RESERVED, v1, InventoryEvents.InventoryReserved.class,
                        e -> reservation(repo, e, e.payload().warehouseId(), e.payload().items(), 1))
                .on(EventTypes.INVENTORY_RELEASED, v1, InventoryEvents.InventoryReleased.class,
                        e -> reservation(repo, e, e.payload().warehouseId(), e.payload().items(), -1))
                // ---- depolar (tam goruntu)
                .on(EventTypes.WAREHOUSE_CREATED, v1, WarehouseEvents.WarehouseCreated.class, e -> {
                    WarehouseEvents.WarehouseCreated p = e.payload();
                    repo.upsertWarehouse(p.warehouseId(), p.code(), p.name(), p.city(), p.country(), p.status(),
                            e.occurredAt());
                    checkpoint(repo, e);
                })
                .on(EventTypes.WAREHOUSE_UPDATED, v1, WarehouseEvents.WarehouseUpdated.class, e -> {
                    WarehouseEvents.WarehouseUpdated p = e.payload();
                    repo.upsertWarehouse(p.warehouseId(), p.code(), p.name(), p.city(), p.country(), p.status(),
                            e.occurredAt());
                    checkpoint(repo, e);
                });
    }

    private static void reservation(ReadModelRepository repo, EventEnvelope<?> e, UUID warehouseId,
                                    List<InventoryEvents.Item> items, int sign) {
        // InventoryReleased: depo/kalem yok ise (saga onayi) etki yoktur.
        if (warehouseId != null && items != null) {
            for (InventoryEvents.Item item : items) {
                if (item.productId() != null && item.quantity() != null) {
                    repo.addStock(warehouseId, item.productId(), BigDecimal.ZERO,
                            item.quantity().multiply(BigDecimal.valueOf(sign)), e.occurredAt());
                }
            }
        }
        checkpoint(repo, e);
    }

    private static void checkpoint(ReadModelRepository repo, EventEnvelope<?> e) {
        repo.touchCheckpoint(e.occurredAt());
    }

    private static String reason(String reason) {
        return reason == null ? null : (reason.length() > 256 ? reason.substring(0, 256) : reason);
    }

    private static OrderUpsert order(UUID id, String number, UUID store, UUID wh, String status, int rank,
                                     Integer unusedItems, String reason, Instant confirmed, Instant ready, Instant shipped,
                                     Instant delivered, Instant terminated, Instant eventAt) {
        return new OrderUpsert(id, number, store, wh, status, rank, null, null, reason, null, confirmed, ready, shipped,
                delivered, terminated, eventAt);
    }

    private static ShipmentUpsert shipment(UUID id, UUID order, String number, UUID wh, UUID store, String status,
                                           int rank, String carrier, Integer packages, Instant created, Instant ready,
                                           Instant dispatched, Instant delivered, Instant cancelled, Instant eventAt) {
        return new ShipmentUpsert(id, order, number, wh, store, status, rank, carrier, packages, created, ready,
                dispatched, delivered, cancelled, eventAt);
    }
}
