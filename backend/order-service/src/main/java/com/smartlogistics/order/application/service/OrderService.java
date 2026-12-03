package com.smartlogistics.order.application.service;

import com.smartlogistics.order.application.command.CreateOrderCommand;
import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.exception.IdempotencyConflictException;
import com.smartlogistics.order.domain.exception.OrderNotFoundException;
import com.smartlogistics.order.domain.exception.ShipmentNotReadyException;
import com.smartlogistics.order.domain.exception.StoreInactiveException;
import com.smartlogistics.order.domain.exception.StoreNotFoundException;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderItem;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStep;
import com.smartlogistics.order.domain.model.Store;
import com.smartlogistics.order.domain.repository.OrderRepository;
import com.smartlogistics.order.domain.repository.PageQuery;
import com.smartlogistics.order.domain.repository.PageResult;
import com.smartlogistics.order.domain.repository.SagaRepository;
import com.smartlogistics.order.domain.repository.StoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    public static final String ACTOR_API = "api";
    public static final String ACTOR_SAGA = "saga";
    static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final OrderRepository orders;
    private final SagaRepository sagas;
    private final StoreRepository stores;
    private final OrderEventPublisher events;
    private final SagaProperties sagaProperties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OrderService(OrderRepository orders, SagaRepository sagas, StoreRepository stores,
                        OrderEventPublisher events, SagaProperties sagaProperties,
                        PlatformTransactionManager txManager, Clock clock) {
        this.orders = orders;
        this.sagas = sagas;
        this.stores = stores;
        this.events = events;
        this.sagaProperties = sagaProperties;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /**
     * Siparis olusturur ve saga'yi baslatir (siparis + saga + OrderCreated event'i tek transaction'da).
     * Idempotency-Key verilirse ayni anahtarla tekrar gelen istek yeni siparis uretmez; farkli icerikle gelirse 409.
     */
    public CreateOrderResult create(CreateOrderCommand cmd, String actor) {
        String key = normalizeKey(cmd.idempotencyKey());
        List<OrderItem> items = cmd.lines() == null ? List.of() : cmd.lines().stream()
                .map(l -> new OrderItem(l.productId(), l.quantity(), l.unit())).toList();
        String fingerprint = fingerprint(cmd.storeId(), cmd.warehouseId(), items);

        if (key != null) {
            Optional<CreateOrderResult> replay = replay(key, fingerprint);
            if (replay.isPresent()) {
                return replay.get();
            }
        }
        try {
            return tx.execute(status -> doCreate(cmd, items, key, fingerprint, actor));
        } catch (DuplicateKeyException e) {
            // Ayni anahtarla eszamanli baska bir istek kazandi; onun sonucunu dondur.
            if (key == null) {
                throw e;
            }
            return replay(key, fingerprint).orElseThrow(() -> e);
        }
    }

    private CreateOrderResult doCreate(CreateOrderCommand cmd, List<OrderItem> items, String key, String fingerprint,
                                       String actor) {
        Instant now = Instant.now(clock);
        Store store = stores.findById(cmd.storeId()).orElseThrow(() -> new StoreNotFoundException(cmd.storeId()));
        if (!store.active()) {
            throw new StoreInactiveException(store.id());
        }
        Order order = Order.create(orders.nextOrderNumber(now), cmd.storeId(), cmd.warehouseId(), items, key,
                fingerprint, actor, now);
        order.startStockReservation(ACTOR_SAGA, now);
        orders.insert(order);
        sagas.insert(SagaInstance.start(order.getId(), now.plus(sagaProperties.reservationTimeout()), now));
        events.orderCreated(order);
        log.info("Order created id={} number={} store={} warehouse={} items={}", order.getId(),
                order.getOrderNumber(), order.getStoreId(), order.getWarehouseId(), order.getItems().size());
        return new CreateOrderResult(order, false);
    }

    private Optional<CreateOrderResult> replay(String key, String fingerprint) {
        return orders.findByIdempotencyKey(key).map(existing -> {
            if (!fingerprint.equals(existing.getRequestFingerprint())) {
                throw new IdempotencyConflictException("Idempotency-Key was already used with a different order request");
            }
            return new CreateOrderResult(existing, true);
        });
    }

    /**
     * Iptal ister (idempotent). Rezervasyon veya hazirlik asamasindaysa compensation baslar: OrderCancellationRequested
     * yayinlanir, Inventory'nin InventoryReleased onayiyla siparis CANCELLED olur.
     */
    public Order cancel(UUID orderId, String reason, String actor) {
        return tx.execute(status -> {
            Instant now = Instant.now(clock);
            Order order = load(orderId);
            if (!order.requestCancellation(blankToNull(reason), actor, now)) {
                return order; // zaten iptal surecinde veya iptal edilmis
            }
            SagaInstance saga = sagas.findByOrderId(orderId)
                    .orElseThrow(() -> new IllegalStateException("Saga missing for order " + orderId));
            orders.update(order);
            if (order.getStatus() == OrderStatus.CANCELLED) {
                saga.cancelled(now);
                events.orderCancelled(order);
            } else {
                saga.compensating(now.plus(sagaProperties.cancellationTimeout()), now);
                events.cancellationRequested(order, order.getCancellationReason(), actor);
            }
            sagas.update(saga);
            log.info("Order cancellation requested id={} status={} by={}", orderId, order.getStatus(), actor);
            return order;
        });
    }

    /** CONFIRMED -> PREPARING (depo operatoru toplamaya basladi). Sevkiyat planlanmadan baslatilamaz. */
    public Order startPreparation(UUID orderId, String actor) {
        return tx.execute(status -> {
            Order order = load(orderId);
            boolean shipmentPending = sagas.findByOrderId(orderId)
                    .map(saga -> saga.getStep() == SagaStep.SHIPMENT_CREATION).orElse(false);
            if (order.getStatus() == OrderStatus.CONFIRMED && shipmentPending) {
                throw new ShipmentNotReadyException(orderId);
            }
            order.startPreparation(actor, Instant.now(clock));
            orders.update(order);
            return order;
        });
    }

    /** PREPARING -> READY_FOR_SHIPMENT. OrderReadyForShipment yayinlanir; Shipment sevkiyati sevke hazir isaretler. */
    public Order markReadyForShipment(UUID orderId, String actor) {
        return tx.execute(status -> {
            Order order = load(orderId);
            order.markReadyForShipment(actor, Instant.now(clock));
            orders.update(order);
            events.readyForShipment(order);
            return order;
        });
    }

    public Order get(UUID orderId) {
        return load(orderId);
    }

    public OrderProcess process(UUID orderId) {
        Order order = load(orderId);
        return new OrderProcess(order, sagas.findByOrderId(orderId).orElse(null));
    }

    public PageResult<Order> search(OrderStatus status, UUID storeId, PageQuery pageQuery) {
        return orders.search(status, storeId, pageQuery);
    }

    private Order load(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be at most " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Istek icerigi parmak izi (kalem sirasindan bagimsiz): ayni anahtarla farkli istek gelirse yakalanir. */
    static String fingerprint(UUID storeId, UUID warehouseId, List<OrderItem> items) {
        StringBuilder sb = new StringBuilder().append(storeId).append('|').append(warehouseId);
        items.stream().sorted(Comparator.comparing(i -> String.valueOf(i.productId()))).forEach(i ->
                sb.append('|').append(i.productId()).append(':')
                        .append(i.quantity() == null ? "null" : i.quantity().stripTrailingZeros().toPlainString())
                        .append(':').append(i.unit()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
