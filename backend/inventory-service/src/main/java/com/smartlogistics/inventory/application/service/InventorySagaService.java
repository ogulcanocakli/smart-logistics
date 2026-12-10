package com.smartlogistics.inventory.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ReservationFailureReasons;
import com.smartlogistics.inventory.application.command.ReserveStockCommand;
import com.smartlogistics.inventory.application.port.InventoryEventPublisher;
import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.repository.ReferenceDataRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Siparis saga'sinin Inventory tarafi. Handler'lar inbox transaction'i icinde calisir.
 *
 * <p>Is kurali sonuclari (stok yok, depo/urun kullanilamaz) DLT'ye gitmez: {@code InventoryReservationFailed}
 * event'i olarak yayinlanir ve saga bunu islemeye devam eder. Yalnizca teknik hatalar istisna olarak yayilir
 * (retry + DLT).
 */
@Service
public class InventorySagaService {

    private static final Logger log = LoggerFactory.getLogger(InventorySagaService.class);

    private final ReservationService reservations;
    private final ReferenceDataRepository refs;
    private final InventoryEventPublisher events;
    private final MeterRegistry meters;

    public InventorySagaService(ReservationService reservations, ReferenceDataRepository refs,
                                InventoryEventPublisher events) {
        this(reservations, refs, events, new SimpleMeterRegistry());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public InventorySagaService(ReservationService reservations, ReferenceDataRepository refs,
                                InventoryEventPublisher events, MeterRegistry meters) {
        this.meters = meters;
        this.reservations = reservations;
        this.refs = refs;
        this.events = events;
    }

    /** OrderCreated -> rezerve et; sonuc InventoryReserved veya InventoryReservationFailed. */
    public void onOrderCreated(EventEnvelope<OrderEvents.OrderCreated> event) {
        OrderEvents.OrderCreated order = event.payload();
        UUID orderId = order.orderId();

        // Referans modeli yalnizca BILINEN kayitlar icin karar verir; bilinmeyen (henuz gelmemis) kayit engel degildir.
        String warehouseStatus = refs.warehouseStatus(order.warehouseId());
        if (warehouseStatus != null && !"ACTIVE".equals(warehouseStatus)) {
            meters.counter("inventory.reservations", "outcome", "rejected").increment();
            fail(orderId, order.warehouseId(), ReservationFailureReasons.WAREHOUSE_NOT_OPERATIONAL, null, null);
            return;
        }
        for (OrderEvents.OrderItem item : order.items()) {
            if (Boolean.FALSE.equals(refs.productActive(item.productId()))) {
                meters.counter("inventory.reservations", "outcome", "rejected").increment();
                fail(orderId, order.warehouseId(), ReservationFailureReasons.PRODUCT_INACTIVE, item.productId(), null);
                return;
            }
        }

        ReserveOutcome outcome = reservations.tryReserve(new ReserveStockCommand(orderId, order.warehouseId(),
                order.items().stream().map(i -> new ReserveStockCommand.Line(i.productId(), i.quantity())).toList()));
        // Rezervasyon sonuclari (stok rezervasyon basarisizlik orani: insufficient_stock + invalid / toplam)
        meters.counter("inventory.reservations", "outcome", outcome.type().name().toLowerCase(java.util.Locale.ROOT))
                .increment();
        switch (outcome.type()) {
            case RESERVED -> log.info("Order {} reserved ({} lines)", orderId, outcome.reservations().size());
            case ALREADY_RESERVED -> {
                // Rezervasyon onceden vardi (ornegin REST ile); saga takilmasin diye sonucu yeniden bildir.
                events.inventoryReserved(orderId, order.warehouseId(), outcome.reservations());
                log.info("Order {} already had reservations; InventoryReserved re-announced", orderId);
            }
            case INSUFFICIENT_STOCK -> {
                InsufficientStockException shortage = outcome.shortage();
                fail(orderId, order.warehouseId(), ReservationFailureReasons.INSUFFICIENT_STOCK,
                        shortage.getProductId(), shortage);
            }
            case INVALID -> {
                log.warn("Order {} has an invalid reservation request: {}", orderId, outcome.detail());
                fail(orderId, order.warehouseId(), ReservationFailureReasons.INVALID_ORDER, null, null);
            }
        }
    }

    /** OrderCancellationRequested -> rezervasyonlari serbest birak ve InventoryReleased ile onayla. */
    public void onOrderCancellationRequested(EventEnvelope<OrderEvents.OrderCancellationRequested> event) {
        UUID orderId = event.payload().orderId();
        int released = reservations.releaseForCancellation(orderId).size();
        log.info("Order {} cancellation: {} reservation line(s) released", orderId, released);
    }

    private void fail(UUID orderId, UUID warehouseId, String reason, UUID productId,
                      InsufficientStockException shortage) {
        events.inventoryReservationFailed(orderId, warehouseId, reason, productId,
                shortage == null ? null : shortage.getRequested(), shortage == null ? null : shortage.getAvailable());
        log.info("Order {} reservation failed: {}", orderId, reason);
    }
}
