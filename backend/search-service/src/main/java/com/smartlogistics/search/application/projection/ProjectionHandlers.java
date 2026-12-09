package com.smartlogistics.search.application.projection;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Olay -> indeks guncellemesi esleme tablosu. Canli tuketiciler ve yeniden olusturma (replay) AYNI esleme kodunu kullanir;
 * fark yalnizca guncellemelerin gittigi {@code sink}'tir.
 *
 * <p>Durum dereceleri (yalnizca ilerler): siparis RESERVING_STOCK 1 &lt; CONFIRMED 2 &lt; CANCELLATION_PENDING 3 &lt;
 * READY_FOR_SHIPMENT 4 &lt; SHIPPED 5 &lt; DELIVERED 6 &lt; CANCELLED 8 &lt; FAILED 9. PREPARING icin olay yoktur
 * (Order Service bir olay yayinlamaz), bu yuzden indekste gorunmez. Sevkiyat CREATED 1 &lt; READY 2 &lt; DISPATCHED 3 &lt;
 * DELIVERED 4 &lt; CANCELLED 5.
 */
public final class ProjectionHandlers {

    private ProjectionHandlers() {
    }

    /** Tum arama projection'lari icin handler kaydi. */
    public static EventHandlers create(Consumer<List<ProjectionUpdate>> sink) {
        int v1 = EventTypes.V1;
        return EventHandlers.create()
                // ---- products
                .on(EventTypes.PRODUCT_CREATED, v1, ProductEvents.ProductCreated.class,
                        e -> sink.accept(List.of(product(e, e.payload().productId(), e.payload().sku(),
                                e.payload().barcode(), e.payload().name(), e.payload().categoryId(),
                                e.payload().unit(), e.payload().active()))))
                .on(EventTypes.PRODUCT_UPDATED, v1, ProductEvents.ProductUpdated.class,
                        e -> sink.accept(List.of(product(e, e.payload().productId(), e.payload().sku(),
                                e.payload().barcode(), e.payload().name(), e.payload().categoryId(),
                                e.payload().unit(), e.payload().active()))))
                .on(EventTypes.PRODUCT_DEACTIVATED, v1, ProductEvents.ProductDeactivated.class,
                        e -> sink.accept(List.of(ProjectionUpdate.latest(IndexEntity.PRODUCTS,
                                e.payload().productId().toString(), fields("active", false), micros(e)))))
                // ---- orders
                .on(EventTypes.ORDER_CREATED, v1, OrderEvents.OrderCreated.class,
                        e -> sink.accept(List.of(orderCreated(e))))
                .on(EventTypes.ORDER_CONFIRMED, v1, OrderEvents.OrderConfirmed.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "CONFIRMED", 2,
                                fields("orderNumber", e.payload().orderNumber(), "storeId", e.payload().storeId(),
                                        "warehouseId", e.payload().warehouseId(), "storeCode", e.payload().storeCode(),
                                        "storeName", e.payload().storeName(), "storeCity", e.payload().storeCity())))))
                .on(EventTypes.ORDER_CANCELLATION_REQUESTED, v1, OrderEvents.OrderCancellationRequested.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "CANCELLATION_PENDING", 3,
                                fields("warehouseId", e.payload().warehouseId(), "reason", e.payload().reason())))))
                .on(EventTypes.ORDER_READY_FOR_SHIPMENT, v1, OrderEvents.OrderReadyForShipment.class,
                        e -> sink.accept(readyForShipment(e)))
                .on(EventTypes.ORDER_SHIPPED, v1, OrderEvents.OrderShipped.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "SHIPPED", 5,
                                fields("orderNumber", e.payload().orderNumber(), "shipmentId", e.payload().shipmentId(),
                                        "storeId", e.payload().storeId())))))
                .on(EventTypes.ORDER_DELIVERED, v1, OrderEvents.OrderDelivered.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "DELIVERED", 6,
                                fields("orderNumber", e.payload().orderNumber(), "shipmentId", e.payload().shipmentId(),
                                        "storeId", e.payload().storeId())))))
                .on(EventTypes.ORDER_CANCELLED, v1, OrderEvents.OrderCancelled.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "CANCELLED", 8,
                                fields("orderNumber", e.payload().orderNumber(), "reason", e.payload().reason(),
                                        "storeId", e.payload().storeId())))))
                .on(EventTypes.ORDER_FAILED, v1, OrderEvents.OrderFailed.class,
                        e -> sink.accept(List.of(order(e, e.payload().orderId(), "FAILED", 9,
                                fields("orderNumber", e.payload().orderNumber(), "reason", e.payload().reason(),
                                        "storeId", e.payload().storeId())))))
                // ---- shipments
                .on(EventTypes.SHIPMENT_CREATED, v1, ShipmentEvents.ShipmentCreated.class,
                        e -> sink.accept(List.of(shipment(e, e.payload().shipmentId(), "CREATED", 1,
                                fields("shipmentNumber", e.payload().shipmentNumber(), "orderId", e.payload().orderId(),
                                        "warehouseId", e.payload().warehouseId(), "orderNumber", e.payload().orderNumber(),
                                        "storeId", e.payload().storeId(), "createdAt", e.occurredAt().toString())))))
                .on(EventTypes.SHIPMENT_DISPATCHED, v1, ShipmentEvents.ShipmentDispatched.class,
                        e -> sink.accept(List.of(shipment(e, e.payload().shipmentId(), "DISPATCHED", 3,
                                fields("orderId", e.payload().orderId(), "carrier", e.payload().carrier(),
                                        "vehiclePlate", e.payload().vehiclePlate(),
                                        "packageCount", e.payload().packageCount(),
                                        "dispatchedAt", string(e.payload().dispatchedAt()))))))
                .on(EventTypes.SHIPMENT_DELIVERED, v1, ShipmentEvents.ShipmentDelivered.class,
                        e -> sink.accept(List.of(shipment(e, e.payload().shipmentId(), "DELIVERED", 4,
                                fields("orderId", e.payload().orderId(), "receivedBy", e.payload().receivedBy(),
                                        "deliveredAt", string(e.payload().deliveredAt()))))))
                .on(EventTypes.SHIPMENT_CANCELLED, v1, ShipmentEvents.ShipmentCancelled.class,
                        e -> sink.accept(List.of(shipment(e, e.payload().shipmentId(), "CANCELLED", 5,
                                fields("orderId", e.payload().orderId(), "cancellationReason", e.payload().reason())))));
    }

    // ------------------------------------------------------------------ esleme

    private static ProjectionUpdate product(EventEnvelope<?> e, UUID id, String sku, String barcode, String name,
                                            UUID categoryId, String unit, boolean active) {
        // Tam goruntu: null alanlar (ornegin silinen barkod) ACIKCA null yazilir.
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("productId", id.toString());
        f.put("sku", sku);
        f.put("barcode", barcode);
        f.put("name", name);
        f.put("categoryId", categoryId == null ? null : categoryId.toString());
        f.put("unit", unit);
        f.put("active", active);
        return ProjectionUpdate.latest(IndexEntity.PRODUCTS, id.toString(), f, micros(e));
    }

    private static ProjectionUpdate orderCreated(EventEnvelope<OrderEvents.OrderCreated> e) {
        OrderEvents.OrderCreated p = e.payload();
        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        if (p.items() != null) {
            for (OrderEvents.OrderItem item : p.items()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("productId", item.productId() == null ? null : item.productId().toString());
                m.put("quantity", item.quantity() == null ? 0 : item.quantity().doubleValue());
                m.put("unit", item.unit());
                items.add(m);
                total = total.add(item.quantity() == null ? BigDecimal.ZERO : item.quantity());
            }
        }
        return order(e, p.orderId(), "RESERVING_STOCK", 1,
                fields("orderNumber", p.orderNumber(), "storeId", p.storeId(), "warehouseId", p.warehouseId(),
                        "items", items, "itemCount", items.size(), "totalQuantity", total.doubleValue(),
                        "createdAt", e.occurredAt().toString()));
    }

    private static List<ProjectionUpdate> readyForShipment(EventEnvelope<OrderEvents.OrderReadyForShipment> e) {
        OrderEvents.OrderReadyForShipment p = e.payload();
        List<ProjectionUpdate> updates = new ArrayList<>();
        updates.add(order(e, p.orderId(), "READY_FOR_SHIPMENT", 4,
                fields("orderNumber", p.orderNumber(), "shipmentId", p.shipmentId())));
        if (p.shipmentId() != null) {
            // Sevkiyat READY olur (Shipment Service de bunu OrderReadyForShipment ile yapar).
            updates.add(shipment(e, p.shipmentId(), "READY", 2,
                    fields("orderId", p.orderId(), "orderNumber", p.orderNumber())));
        }
        return updates;
    }

    private static ProjectionUpdate order(EventEnvelope<?> e, UUID orderId, String status, int rank,
                                          Map<String, Object> fields) {
        return ProjectionUpdate.ranked(IndexEntity.ORDERS, orderId.toString(), withId(fields, "orderId", orderId), status,
                rank, micros(e));
    }

    private static ProjectionUpdate shipment(EventEnvelope<?> e, UUID shipmentId, String status, int rank,
                                             Map<String, Object> fields) {
        return ProjectionUpdate.ranked(IndexEntity.SHIPMENTS, shipmentId.toString(),
                withId(fields, "shipmentId", shipmentId), status, rank, micros(e));
    }

    private static Map<String, Object> withId(Map<String, Object> fields, String idField, UUID id) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put(idField, id.toString());
        f.putAll(fields);
        return f;
    }

    /** Anahtar/deger ciftlerinden harita; NULL degerler ATLANIR (eksik alan, onceki bilgiyi silmemeli). UUID -> String. */
    private static Map<String, Object> fields(Object... keyValues) {
        Map<String, Object> f = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            Object value = keyValues[i + 1];
            if (value != null) {
                f.put((String) keyValues[i], value instanceof UUID uuid ? uuid.toString() : value);
            }
        }
        return f;
    }

    private static String string(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    /** Olayin mikrosaniye cinsinden zamani (siralama/surum korumasi). */
    static long micros(EventEnvelope<?> e) {
        Instant t = e.occurredAt() == null ? Instant.EPOCH : e.occurredAt();
        return t.getEpochSecond() * 1_000_000L + t.getNano() / 1_000L;
    }
}
