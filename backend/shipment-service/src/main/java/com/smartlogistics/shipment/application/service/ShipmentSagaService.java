package com.smartlogistics.shipment.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ShipmentFailureReasons;
import com.smartlogistics.shipment.application.port.ShipmentEventPublisher;
import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentItem;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Siparis saga'sinin Shipment adimi. Handler'lar inbox transaction'i icinde calisir (islendi kaydi + degisiklik +
 * giden event atomik). Is kurali sonuclari DLT'ye gitmez, event olarak saga'ya doner.
 *
 * <ul>
 *   <li>OrderConfirmed -> sevkiyat planla: ShipmentCreated veya ShipmentCreationFailed.</li>
 *   <li>OrderReadyForShipment -> CREATED sevkiyati READY yap.</li>
 *   <li>OrderCancellationRequested -> henuz sevk edilmemis sevkiyati iptal et.</li>
 * </ul>
 */
@Service
public class ShipmentSagaService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentSagaService.class);
    static final String ACTOR = "saga";

    private final ShipmentRepository shipments;
    private final ShipmentEventPublisher events;
    private final ShipmentProperties properties;
    private final Clock clock;

    public ShipmentSagaService(ShipmentRepository shipments, ShipmentEventPublisher events,
                               ShipmentProperties properties, Clock clock) {
        this.shipments = shipments;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    /** OrderConfirmed -> sevkiyat planla (idempotent: siparis basina tek sevkiyat). */
    public void onOrderConfirmed(EventEnvelope<OrderEvents.OrderConfirmed> event) {
        OrderEvents.OrderConfirmed order = event.payload();

        Optional<Shipment> existing = shipments.findByOrderId(order.orderId());
        if (existing.isPresent()) {
            Shipment s = existing.get();
            if (s.getStatus() == ShipmentStatus.CREATED || s.getStatus() == ShipmentStatus.READY) {
                // Ayni siparis icin tekrar geldi (ornegin yeniden yayin): saga takilmasin diye sonucu yeniden bildir.
                events.shipmentCreated(s);
                log.info("Order {} already has shipment {}; ShipmentCreated re-announced", order.orderId(),
                        s.getShipmentNumber());
            } else {
                log.warn("Order {} already has shipment {} in status {}; nothing to do", order.orderId(),
                        s.getShipmentNumber(), s.getStatus());
            }
            return;
        }
        if (order.items() == null || order.items().isEmpty() || order.warehouseId() == null) {
            // Eski/eksik sozlesme: sevkiyat planlanamaz; saga telafiye gecer.
            events.shipmentCreationFailed(order.orderId(), ShipmentFailureReasons.INVALID_REQUEST,
                    "OrderConfirmed carries no items or warehouse");
            return;
        }
        List<ShipmentItem> items = order.items().stream()
                .map(i -> new ShipmentItem(i.productId(), i.quantity(), i.unit())).toList();
        BigDecimal total = items.stream().map(ShipmentItem::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(properties.maxTotalQuantity()) > 0) {
            events.shipmentCreationFailed(order.orderId(), ShipmentFailureReasons.CAPACITY_EXCEEDED,
                    "total quantity " + total.stripTrailingZeros().toPlainString() + " exceeds capacity "
                            + properties.maxTotalQuantity().stripTrailingZeros().toPlainString());
            log.info("Shipment for order {} rejected: capacity exceeded", order.orderId());
            return;
        }
        Instant now = Instant.now(clock);
        Shipment shipment = Shipment.create(shipments.nextShipmentNumber(now), order.orderId(), order.orderNumber(),
                order.warehouseId(), order.storeId(), order.storeName(), order.storeCity(), items, ACTOR, now);
        shipments.insert(shipment);
        events.shipmentCreated(shipment);
        log.info("Shipment {} planned for order {}", shipment.getShipmentNumber(), order.orderId());
    }

    /** OrderReadyForShipment -> CREATED sevkiyati READY yap (baska durumlarda yok sayilir). */
    public void onOrderReadyForShipment(EventEnvelope<OrderEvents.OrderReadyForShipment> event) {
        UUID orderId = event.payload().orderId();
        Optional<Shipment> found = shipments.findByOrderId(orderId);
        if (found.isEmpty()) {
            log.warn("OrderReadyForShipment for order {} but no shipment exists; ignored", orderId);
            return;
        }
        Shipment shipment = found.get();
        if (shipment.getStatus() != ShipmentStatus.CREATED) {
            log.info("OrderReadyForShipment ignored order={} shipment status={}", orderId, shipment.getStatus());
            return;
        }
        shipment.markReady(ACTOR, Instant.now(clock));
        shipments.update(shipment);
        log.info("Shipment {} is ready for dispatch", shipment.getShipmentNumber());
    }

    /** OrderCancellationRequested -> henuz sevk edilmemis sevkiyati iptal et (idempotent). */
    public void onOrderCancellationRequested(EventEnvelope<OrderEvents.OrderCancellationRequested> event) {
        OrderEvents.OrderCancellationRequested p = event.payload();
        Optional<Shipment> found = shipments.findByOrderId(p.orderId());
        if (found.isEmpty()) {
            log.info("Cancellation of order {}: no shipment to cancel", p.orderId());
            return;
        }
        Shipment shipment = found.get();
        if (shipment.getStatus() == ShipmentStatus.CANCELLED) {
            return;
        }
        if (!shipment.getStatus().isCancellable()) {
            // Siparis, sevkiyat basladiktan sonra iptal edilemez; buraya gelinmemeli. Gelirse gorunur kil, bozma.
            log.error("Order {} cancellation requested but shipment {} is already {}; manual follow-up required",
                    p.orderId(), shipment.getShipmentNumber(), shipment.getStatus());
            return;
        }
        shipment.cancel(p.reason(), ACTOR, Instant.now(clock));
        shipments.update(shipment);
        events.shipmentCancelled(shipment, p.reason());
        log.info("Shipment {} cancelled (order {} cancellation: {})", shipment.getShipmentNumber(), p.orderId(),
                p.reason());
    }
}
