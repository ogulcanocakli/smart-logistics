package com.smartlogistics.order.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.repository.OrderRepository;
import com.smartlogistics.order.domain.repository.SagaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Saga orchestrator'in Inventory cevaplarina tepkisi. Handler'lar inbox transaction'i icinde calisir
 * (islendi kaydi + durum gecisi + giden event atomik). Beklenmedik/gec gelen event'ler guvenle yok sayilir:
 * handler'lar durum bazli ve idempotenttir.
 */
@Service
public class OrderSagaService {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaService.class);

    private final OrderRepository orders;
    private final SagaRepository sagas;
    private final OrderEventPublisher events;
    private final Clock clock;

    public OrderSagaService(OrderRepository orders, SagaRepository sagas, OrderEventPublisher events, Clock clock) {
        this.orders = orders;
        this.sagas = sagas;
        this.events = events;
        this.clock = clock;
    }

    /** Stok rezerve edildi: RESERVING_STOCK -> CONFIRMED. */
    public void onInventoryReserved(EventEnvelope<InventoryEvents.InventoryReserved> event) {
        UUID orderId = event.payload().orderId();
        Optional<Order> found = find(orderId, event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        if (order.getStatus() != OrderStatus.RESERVING_STOCK) {
            // CANCELLATION_PENDING: iptal sirasinda rezervasyon tamamlandi; serbest birakma zaten talep edildi.
            log.info("InventoryReserved ignored order={} status={}", orderId, order.getStatus());
            return;
        }
        Instant now = Instant.now(clock);
        SagaInstance saga = saga(orderId);
        order.confirm(OrderService.ACTOR_SAGA, now);
        saga.reservationConfirmed(now);
        orders.update(order);
        sagas.update(saga);
        events.orderConfirmed(order);
        log.info("Order confirmed id={} number={}", orderId, order.getOrderNumber());
    }

    /** Rezervasyon is kurali nedeniyle basarisiz: RESERVING_STOCK -> FAILED (compensation gerekmez). */
    public void onReservationFailed(EventEnvelope<InventoryEvents.InventoryReservationFailed> event) {
        InventoryEvents.InventoryReservationFailed p = event.payload();
        Optional<Order> found = find(p.orderId(), event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        if (order.getStatus() != OrderStatus.RESERVING_STOCK) {
            // CANCELLATION_PENDING: iptal zaten talep edildi; InventoryReleased onayi beklenir.
            log.info("InventoryReservationFailed ignored order={} status={}", p.orderId(), order.getStatus());
            return;
        }
        Instant now = Instant.now(clock);
        SagaInstance saga = saga(p.orderId());
        String detail = detail(p);
        order.failReservation(p.reason(), detail, OrderService.ACTOR_SAGA, now);
        saga.reservationFailed(now);
        orders.update(order);
        sagas.update(saga);
        events.orderFailed(order, p.reason(), detail);
        log.info("Order failed id={} reason={}", p.orderId(), p.reason());
    }

    /** Compensation onaylandi: CANCELLATION_PENDING -> CANCELLED. */
    public void onInventoryReleased(EventEnvelope<InventoryEvents.InventoryReleased> event) {
        UUID orderId = event.payload().orderId();
        Optional<Order> found = find(orderId, event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        if (order.getStatus() != OrderStatus.CANCELLATION_PENDING) {
            log.info("InventoryReleased ignored order={} status={}", orderId, order.getStatus());
            return;
        }
        Instant now = Instant.now(clock);
        SagaInstance saga = saga(orderId);
        order.completeCancellation(OrderService.ACTOR_SAGA, now);
        saga.cancelled(now);
        orders.update(order);
        sagas.update(saga);
        events.orderCancelled(order);
        log.info("Order cancelled id={} number={}", orderId, order.getOrderNumber());
    }

    private Optional<Order> find(UUID orderId, EventEnvelope<?> event) {
        Optional<Order> order = orders.findById(orderId);
        if (order.isEmpty()) {
            // Bu servis siparisi olusturmadan once event gelemez; bilinmeyen siparis yok sayilir (DLT'ye gonderilmez).
            log.warn("Event {} ({}) refers to unknown order {}; ignored", event.eventId(), event.eventType(), orderId);
        }
        return order;
    }

    private SagaInstance saga(UUID orderId) {
        return sagas.findByOrderId(orderId)
                .orElseThrow(() -> new IllegalStateException("Saga missing for order " + orderId));
    }

    private static String detail(InventoryEvents.InventoryReservationFailed p) {
        if (p.productId() == null) {
            return null;
        }
        return "product " + p.productId() + (p.requested() == null ? ""
                : ": requested " + p.requested().toPlainString() + ", available "
                + (p.available() == null ? "0" : p.available().toPlainString()));
    }
}
