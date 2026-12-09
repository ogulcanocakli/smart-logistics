package com.smartlogistics.search;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.messaging.EventSerializer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Test olaylari: zarf + yuk. {@code at} olayin olusma zamanidir (sira/surum korumasini denemek icin kontrol edilir). */
public final class TestEvents {

    private static final EventSerializer SERIALIZER = new EventSerializer();

    private TestEvents() {
    }

    public static <T> EventEnvelope<T> envelope(String type, String aggregateType, UUID aggregateId, Instant at, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, aggregateType, aggregateId.toString(), at, "corr-test",
                null, "test-producer", payload);
    }

    public static String json(EventEnvelope<?> envelope) {
        return SERIALIZER.serialize(envelope);
    }

    // ------------------------------------------------------------------ product

    public static EventEnvelope<ProductEvents.ProductCreated> productCreated(UUID id, String sku, String barcode,
                                                                            String name, UUID category, Instant at) {
        return envelope(EventTypes.PRODUCT_CREATED, "Product", id, at,
                new ProductEvents.ProductCreated(id, sku, barcode, name, category, "PIECE", true));
    }

    public static EventEnvelope<ProductEvents.ProductUpdated> productUpdated(UUID id, String sku, String barcode,
                                                                            String name, UUID category, boolean active,
                                                                            Instant at) {
        return envelope(EventTypes.PRODUCT_UPDATED, "Product", id, at,
                new ProductEvents.ProductUpdated(id, sku, barcode, name, category, "PIECE", active));
    }

    public static EventEnvelope<ProductEvents.ProductDeactivated> productDeactivated(UUID id, String sku, Instant at) {
        return envelope(EventTypes.PRODUCT_DEACTIVATED, "Product", id, at, new ProductEvents.ProductDeactivated(id, sku));
    }

    // ------------------------------------------------------------------ order

    public static EventEnvelope<OrderEvents.OrderCreated> orderCreated(UUID id, String number, UUID store, UUID warehouse,
                                                                      UUID product, String quantity, Instant at) {
        return envelope(EventTypes.ORDER_CREATED, "Order", id, at, new OrderEvents.OrderCreated(id, number, store,
                warehouse, List.of(new OrderEvents.OrderItem(product, new BigDecimal(quantity), "PIECE"))));
    }

    public static EventEnvelope<OrderEvents.OrderConfirmed> orderConfirmed(UUID id, String number, UUID store,
                                                                          UUID warehouse, String storeName, Instant at) {
        return envelope(EventTypes.ORDER_CONFIRMED, "Order", id, at, new OrderEvents.OrderConfirmed(id, number, warehouse,
                store, "ST-1", storeName, "Istanbul", List.of()));
    }

    public static EventEnvelope<OrderEvents.OrderReadyForShipment> orderReady(UUID id, String number, UUID shipment,
                                                                             Instant at) {
        return envelope(EventTypes.ORDER_READY_FOR_SHIPMENT, "Order", id, at,
                new OrderEvents.OrderReadyForShipment(id, number, shipment));
    }

    public static EventEnvelope<OrderEvents.OrderShipped> orderShipped(UUID id, String number, UUID shipment, UUID store,
                                                                      Instant at) {
        return envelope(EventTypes.ORDER_SHIPPED, "Order", id, at, new OrderEvents.OrderShipped(id, number, shipment, store));
    }

    public static EventEnvelope<OrderEvents.OrderDelivered> orderDelivered(UUID id, String number, UUID shipment,
                                                                          UUID store, Instant at) {
        return envelope(EventTypes.ORDER_DELIVERED, "Order", id, at,
                new OrderEvents.OrderDelivered(id, number, shipment, store));
    }

    public static EventEnvelope<OrderEvents.OrderFailed> orderFailed(UUID id, String number, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_FAILED, "Order", id, at,
                new OrderEvents.OrderFailed(id, number, "INSUFFICIENT_STOCK", "detail", store));
    }

    public static EventEnvelope<OrderEvents.OrderCancelled> orderCancelled(UUID id, String number, UUID store, Instant at) {
        return envelope(EventTypes.ORDER_CANCELLED, "Order", id, at,
                new OrderEvents.OrderCancelled(id, number, "customer request", store));
    }

    public static EventEnvelope<OrderEvents.OrderCancellationRequested> orderCancellationRequested(UUID id, UUID warehouse,
                                                                                                  Instant at) {
        return envelope(EventTypes.ORDER_CANCELLATION_REQUESTED, "Order", id, at,
                new OrderEvents.OrderCancellationRequested(id, warehouse, "customer request", "api"));
    }

    // ------------------------------------------------------------------ shipment

    public static EventEnvelope<ShipmentEvents.ShipmentCreated> shipmentCreated(UUID id, String number, UUID order,
                                                                               String orderNumber, UUID warehouse,
                                                                               UUID store, Instant at) {
        return envelope(EventTypes.SHIPMENT_CREATED, "Shipment", id, at,
                new ShipmentEvents.ShipmentCreated(id, number, order, warehouse, orderNumber, store));
    }

    public static EventEnvelope<ShipmentEvents.ShipmentDispatched> shipmentDispatched(UUID id, UUID order, String carrier,
                                                                                     String plate, Instant at) {
        return envelope(EventTypes.SHIPMENT_DISPATCHED, "Shipment", id, at,
                new ShipmentEvents.ShipmentDispatched(id, order, carrier, plate, 3, at));
    }

    public static EventEnvelope<ShipmentEvents.ShipmentDelivered> shipmentDelivered(UUID id, UUID order, Instant at) {
        return envelope(EventTypes.SHIPMENT_DELIVERED, "Shipment", id, at,
                new ShipmentEvents.ShipmentDelivered(id, order, "Store Manager", at));
    }
}
