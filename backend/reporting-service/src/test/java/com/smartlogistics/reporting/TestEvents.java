package com.smartlogistics.reporting;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.messaging.EventSerializer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Test olaylari: {@code at} olayin olusma zamanidir. */
public final class TestEvents {

    private static final EventSerializer SERIALIZER = new EventSerializer();

    private TestEvents() {
    }

    public static <T> EventEnvelope<T> envelope(String type, String aggregate, UUID id, Instant at, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, aggregate, id.toString(), at, "corr-test", null,
                "test-producer", payload);
    }

    public static String json(EventEnvelope<?> e) {
        return SERIALIZER.serialize(e);
    }

    public static EventEnvelope<OrderEvents.OrderCreated> orderCreated(UUID id, String number, UUID store, UUID wh,
                                                                      String quantity, Instant at) {
        return envelope(EventTypes.ORDER_CREATED, "Order", id, at, new OrderEvents.OrderCreated(id, number, store, wh,
                List.of(new OrderEvents.OrderItem(UUID.randomUUID(), new BigDecimal(quantity), "PIECE"),
                        new OrderEvents.OrderItem(UUID.randomUUID(), new BigDecimal("1"), "PIECE"))));
    }

    public static EventEnvelope<OrderEvents.OrderConfirmed> orderConfirmed(UUID id, String number, UUID store, UUID wh,
                                                                          Instant at) {
        return envelope(EventTypes.ORDER_CONFIRMED, "Order", id, at,
                new OrderEvents.OrderConfirmed(id, number, wh, store, "ST-1", "Kadikoy", "Istanbul", List.of()));
    }

    public static EventEnvelope<OrderEvents.OrderReadyForShipment> orderReady(UUID id, String number, UUID shipment, Instant at) {
        return envelope(EventTypes.ORDER_READY_FOR_SHIPMENT, "Order", id, at,
                new OrderEvents.OrderReadyForShipment(id, number, shipment));
    }

    public static EventEnvelope<OrderEvents.OrderShipped> orderShipped(UUID id, String number, UUID shipment, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_SHIPPED, "Order", id, at, new OrderEvents.OrderShipped(id, number, shipment, store));
    }

    public static EventEnvelope<OrderEvents.OrderDelivered> orderDelivered(UUID id, String number, UUID shipment, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_DELIVERED, "Order", id, at, new OrderEvents.OrderDelivered(id, number, shipment, store));
    }

    public static EventEnvelope<OrderEvents.OrderFailed> orderFailed(UUID id, String number, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_FAILED, "Order", id, at,
                new OrderEvents.OrderFailed(id, number, "INSUFFICIENT_STOCK", "x", store));
    }

    public static EventEnvelope<OrderEvents.OrderCancelled> orderCancelled(UUID id, String number, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_CANCELLED, "Order", id, at, new OrderEvents.OrderCancelled(id, number, "customer", store));
    }

    public static EventEnvelope<ShipmentEvents.ShipmentCreated> shipmentCreated(UUID id, String number, UUID order, UUID wh,
                                                                               UUID store, Instant at) {
        return envelope(EventTypes.SHIPMENT_CREATED, "Shipment", id, at,
                new ShipmentEvents.ShipmentCreated(id, number, order, wh, "ORD-X", store));
    }

    public static EventEnvelope<ShipmentEvents.ShipmentDispatched> shipmentDispatched(UUID id, UUID order, String carrier, Instant at) {
        return envelope(EventTypes.SHIPMENT_DISPATCHED, "Shipment", id, at,
                new ShipmentEvents.ShipmentDispatched(id, order, carrier, "34 ABC 123", 2, at));
    }

    public static EventEnvelope<ShipmentEvents.ShipmentDelivered> shipmentDelivered(UUID id, UUID order, Instant at) {
        return envelope(EventTypes.SHIPMENT_DELIVERED, "Shipment", id, at,
                new ShipmentEvents.ShipmentDelivered(id, order, "Manager", at));
    }

    public static EventEnvelope<InventoryEvents.StockAdjusted> stockAdjusted(UUID wh, UUID product, String delta, Instant at) {
        BigDecimal d = new BigDecimal(delta);
        return envelope(EventTypes.STOCK_ADJUSTED, "StockItem", wh, at, new InventoryEvents.StockAdjusted(UUID.randomUUID(), wh,
                product, d.signum() >= 0 ? "IN" : "OUT", d.abs(), d, d, BigDecimal.ZERO, null));
    }

    public static EventEnvelope<InventoryEvents.InventoryReserved> reserved(UUID order, UUID wh, UUID product, String qty, Instant at) {
        return envelope(EventTypes.INVENTORY_RESERVED, "StockReservation", order, at, new InventoryEvents.InventoryReserved(order, wh,
                List.of(new InventoryEvents.Item(product, new BigDecimal(qty)))));
    }

    public static EventEnvelope<InventoryEvents.InventoryReleased> released(UUID order, UUID wh, UUID product, String qty, Instant at) {
        return envelope(EventTypes.INVENTORY_RELEASED, "StockReservation", order, at, new InventoryEvents.InventoryReleased(order, wh,
                List.of(new InventoryEvents.Item(product, new BigDecimal(qty)))));
    }

    public static EventEnvelope<InventoryEvents.InventoryReleased> releasedAck(UUID order, Instant at) {
        return envelope(EventTypes.INVENTORY_RELEASED, "StockReservation", order, at,
                new InventoryEvents.InventoryReleased(order, null, List.of()));
    }

    public static EventEnvelope<WarehouseEvents.WarehouseCreated> warehouseCreated(UUID id, String code, String name, String city, Instant at) {
        return envelope(EventTypes.WAREHOUSE_CREATED, "Warehouse", id, at, new WarehouseEvents.WarehouseCreated(id, code, name, city, "TR", "ACTIVE"));
    }

    public static EventEnvelope<WarehouseEvents.WarehouseUpdated> warehouseUpdated(UUID id, String code, String name, String city, Instant at) {
        return envelope(EventTypes.WAREHOUSE_UPDATED, "Warehouse", id, at, new WarehouseEvents.WarehouseUpdated(id, code, name, city, "TR", "MAINTENANCE"));
    }
}
