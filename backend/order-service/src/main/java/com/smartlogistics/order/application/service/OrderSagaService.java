package com.smartlogistics.order.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStep;
import com.smartlogistics.order.domain.model.Store;
import com.smartlogistics.order.domain.repository.OrderRepository;
import com.smartlogistics.order.domain.repository.SagaRepository;
import com.smartlogistics.order.domain.repository.StoreRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Saga orchestrator'in Inventory ve Shipment cevaplarina tepkisi. Handler'lar inbox transaction'i icinde calisir
 * (islendi kaydi + durum gecisi + giden event atomik). Beklenmedik/gec gelen event'ler guvenle yok sayilir:
 * handler'lar durum bazli ve idempotenttir (bkz. ADR-007).
 *
 * <pre>
 * RESERVING_STOCK --InventoryReserved--> CONFIRMED (saga: SHIPMENT_CREATION) --ShipmentCreated--> (saga: FULFILLMENT)
 *      |                                      |  ShipmentCreationFailed / zaman asimi
 *      | InventoryReservationFailed           v
 *      v                              CANCELLATION_PENDING --InventoryReleased--> FAILED
 *    FAILED
 * READY_FOR_SHIPMENT --ShipmentDispatched--> SHIPPED --ShipmentDelivered--> DELIVERED (saga COMPLETED)
 * </pre>
 */
@Service
public class OrderSagaService {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaService.class);

    public static final String ACTOR_SHIPMENT = "shipment-service";
    public static final String REASON_SHIPMENT_CREATION_FAILED = "SHIPMENT_CREATION_FAILED";

    private final OrderRepository orders;
    private final SagaRepository sagas;
    private final StoreRepository stores;
    private final OrderEventPublisher events;
    private final SagaProperties properties;
    private final Clock clock;
    private final Timer completionTimer;

    public OrderSagaService(OrderRepository orders, SagaRepository sagas, StoreRepository stores,
                            OrderEventPublisher events, SagaProperties properties, Clock clock) {
        this(orders, sagas, stores, events, properties, clock, new SimpleMeterRegistry());
    }

    @Autowired
    public OrderSagaService(OrderRepository orders, SagaRepository sagas, StoreRepository stores,
                            OrderEventPublisher events, SagaProperties properties, Clock clock,
                            MeterRegistry meters) {
        this.completionTimer = Timer.builder("orders.completion.duration")
                .description("Time from order creation to delivery (saga completed)")
                .publishPercentileHistogram().register(meters);
        this.orders = orders;
        this.sagas = sagas;
        this.stores = stores;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ Inventory cevaplari

    /** Stok rezerve edildi: RESERVING_STOCK -> CONFIRMED; sevkiyatin planlanmasi beklenir. */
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
        Store store = stores.findById(order.getStoreId())
                .orElseThrow(() -> new IllegalStateException("Store missing for order " + orderId));
        SagaInstance saga = saga(orderId);
        order.confirm(OrderService.ACTOR_SAGA, now);
        saga.reservationConfirmed(now.plus(properties.shipmentTimeout()), now);
        orders.update(order);
        sagas.update(saga);
        events.orderConfirmed(order, store); // Shipment Service sevkiyati bununla planlar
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

    /**
     * Compensation onaylandi: CANCELLATION_PENDING -> CANCELLED (kullanici iptali) veya -> FAILED (hata kaynakli
     * telafi, ornegin sevkiyat olusturulamadi).
     */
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
        if (order.isFailureCompensation()) {
            String reason = order.getFailureReason();
            order.completeCompensation(OrderService.ACTOR_SAGA, now);
            saga.failed(now);
            orders.update(order);
            sagas.update(saga);
            events.orderFailed(order, reason, "Stock released; the order could not be fulfilled");
            log.info("Order failed after compensation id={} reason={}", orderId, reason);
            return;
        }
        order.completeCancellation(OrderService.ACTOR_SAGA, now);
        saga.cancelled(now);
        orders.update(order);
        sagas.update(saga);
        events.orderCancelled(order);
        log.info("Order cancelled id={} number={}", orderId, order.getOrderNumber());
    }

    // ------------------------------------------------------------------ Shipment cevaplari

    /** Sevkiyat planlandi: saga FULFILLMENT adimina gecer, siparis sevkiyatin kimligini tutar. */
    public void onShipmentCreated(EventEnvelope<ShipmentEvents.ShipmentCreated> event) {
        ShipmentEvents.ShipmentCreated p = event.payload();
        Optional<Order> found = find(p.orderId(), event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        SagaInstance saga = saga(p.orderId());
        if (order.getStatus() != OrderStatus.CONFIRMED || saga.getStep() != SagaStep.SHIPMENT_CREATION) {
            // Ornegin kullanici iptal etti: Shipment, OrderCancellationRequested ile sevkiyati iptal eder.
            log.info("ShipmentCreated ignored order={} status={} step={}", p.orderId(), order.getStatus(),
                    saga.getStep());
            return;
        }
        Instant now = Instant.now(clock);
        order.attachShipment(p.shipmentId(), now);
        saga.shipmentCreated(now);
        orders.update(order);
        sagas.update(saga);
        log.info("Shipment {} planned for order {}", p.shipmentNumber(), p.orderId());
    }

    /** Sevkiyat olusturulamadi: stok serbest birakilarak telafi baslar; siparis sonunda FAILED olur. */
    public void onShipmentCreationFailed(EventEnvelope<ShipmentEvents.ShipmentCreationFailed> event) {
        ShipmentEvents.ShipmentCreationFailed p = event.payload();
        Optional<Order> found = find(p.orderId(), event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        SagaInstance saga = saga(p.orderId());
        if (order.getStatus() != OrderStatus.CONFIRMED || saga.getStep() != SagaStep.SHIPMENT_CREATION) {
            log.info("ShipmentCreationFailed ignored order={} status={} step={}", p.orderId(), order.getStatus(),
                    saga.getStep());
            return;
        }
        startShipmentCompensation(order, saga, REASON_SHIPMENT_CREATION_FAILED, OrderService.ACTOR_SAGA);
        log.warn("Shipment creation failed for order {} ({}): {}", p.orderId(), p.reason(), p.detail());
    }

    /** Sevkiyat depodan cikti: READY_FOR_SHIPMENT -> SHIPPED. */
    public void onShipmentDispatched(EventEnvelope<ShipmentEvents.ShipmentDispatched> event) {
        UUID orderId = event.payload().orderId();
        Optional<Order> found = find(orderId, event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        if (order.getStatus() != OrderStatus.READY_FOR_SHIPMENT) {
            log.warn("ShipmentDispatched ignored order={} status={}", orderId, order.getStatus());
            return;
        }
        order.markShipped(ACTOR_SHIPMENT, Instant.now(clock));
        orders.update(order);
        events.orderShipped(order);
        log.info("Order shipped id={}", orderId);
    }

    /** Sevkiyat teslim edildi: SHIPPED -> DELIVERED, saga basariyla tamamlanir. */
    public void onShipmentDelivered(EventEnvelope<ShipmentEvents.ShipmentDelivered> event) {
        UUID orderId = event.payload().orderId();
        Optional<Order> found = find(orderId, event);
        if (found.isEmpty()) {
            return;
        }
        Order order = found.get();
        if (order.getStatus() != OrderStatus.SHIPPED) {
            log.warn("ShipmentDelivered ignored order={} status={}", orderId, order.getStatus());
            return;
        }
        Instant now = Instant.now(clock);
        SagaInstance saga = saga(orderId);
        order.markDelivered(ACTOR_SHIPMENT, now);
        saga.completed(now);
        orders.update(order);
        sagas.update(saga);
        events.orderDelivered(order);
        completionTimer.record(Duration.between(order.getCreatedAt(), now));
        log.info("Order delivered id={}", orderId);
    }

    /** Hata kaynakli telafi: siparis CANCELLATION_PENDING'e, saga COMPENSATING'e alinir ve serbest birakma istenir. */
    void startShipmentCompensation(Order order, SagaInstance saga, String failureReason, String actor) {
        Instant now = Instant.now(clock);
        order.requestCompensation(failureReason, actor, now);
        saga.compensating(now.plus(properties.cancellationTimeout()), now);
        orders.update(order);
        sagas.update(saga);
        events.cancellationRequested(order, failureReason, actor);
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
