package com.smartlogistics.shipment.infrastructure;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.shipment.application.service.ShipmentSagaService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Testlerde Order event'lerini dogrudan saga servisine vererek (inbox transaction'ini taklit ederek) sevkiyat uretir. */
final class ShipmentTestSupport {

    static final UUID WAREHOUSE = UUID.randomUUID();

    private ShipmentTestSupport() {
    }

    static OrderEvents.OrderConfirmed confirmed(UUID orderId, String quantity) {
        return confirmed(orderId, quantity, UUID.randomUUID());
    }

    static OrderEvents.OrderConfirmed confirmed(UUID orderId, String quantity, UUID storeId) {
        return new OrderEvents.OrderConfirmed(orderId, "ORD-" + orderId.toString().substring(0, 8), WAREHOUSE,
                storeId, "ST-1", "Kadikoy Magaza", "Istanbul",
                List.of(new OrderEvents.OrderItem(UUID.randomUUID(), new BigDecimal(quantity), "PIECE")));
    }

    static <T> EventEnvelope<T> envelope(String type, UUID orderId, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, "Order", orderId.toString(), Instant.now(), "corr-" + orderId,
                null, "test-order-service", payload);
    }

    static void inTx(PlatformTransactionManager txManager, Runnable work) {
        new TransactionTemplate(txManager).executeWithoutResult(status -> work.run());
    }

    static void orderConfirmed(PlatformTransactionManager tm, ShipmentSagaService saga, UUID orderId, String quantity) {
        inTx(tm, () -> saga.onOrderConfirmed(envelope("OrderConfirmed", orderId, confirmed(orderId, quantity))));
    }

    static void orderConfirmed(PlatformTransactionManager tm, ShipmentSagaService saga, UUID orderId, String quantity,
                               UUID storeId) {
        inTx(tm, () -> saga.onOrderConfirmed(envelope("OrderConfirmed", orderId, confirmed(orderId, quantity, storeId))));
    }

    static void orderReady(PlatformTransactionManager tm, ShipmentSagaService saga, UUID orderId) {
        inTx(tm, () -> saga.onOrderReadyForShipment(envelope("OrderReadyForShipment", orderId,
                new OrderEvents.OrderReadyForShipment(orderId, "ORD-X", null))));
    }

    static void orderCancellation(PlatformTransactionManager tm, ShipmentSagaService saga, UUID orderId, String reason) {
        inTx(tm, () -> saga.onOrderCancellationRequested(envelope("OrderCancellationRequested", orderId,
                new OrderEvents.OrderCancellationRequested(orderId, WAREHOUSE, reason, "api"))));
    }
}
