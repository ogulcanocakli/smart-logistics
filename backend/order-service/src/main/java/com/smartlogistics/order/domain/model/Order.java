package com.smartlogistics.order.domain.model;

import com.smartlogistics.order.domain.exception.InvalidOrderTransitionException;
import com.smartlogistics.order.domain.exception.OrderNotCancellableException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Order aggregate'i. Durum gecisleri yalnizca bu sinifin metotlariyla ve durum makinesine uygun yapilir. */
public class Order {

    public static final int MAX_ITEMS = 100;

    private final UUID id;
    private final String orderNumber;
    private final UUID storeId;
    private final UUID warehouseId;
    private OrderStatus status;
    private String failureReason;
    private String cancellationReason;
    private UUID shipmentId;
    private final String idempotencyKey;
    private final String requestFingerprint;
    private final List<OrderItem> items;
    private final Instant createdAt;
    private Instant updatedAt;
    private long version;
    private final List<StatusChange> history;
    private final List<StatusChange> unsaved = new ArrayList<>();

    private Order(UUID id, String orderNumber, UUID storeId, UUID warehouseId, OrderStatus status,
                  String failureReason, String cancellationReason, UUID shipmentId, String idempotencyKey,
                  String requestFingerprint, List<OrderItem> items, Instant createdAt, Instant updatedAt,
                  long version, List<StatusChange> history) {
        this.id = id;
        this.orderNumber = orderNumber;
        this.storeId = storeId;
        this.warehouseId = warehouseId;
        this.status = status;
        this.failureReason = failureReason;
        this.cancellationReason = cancellationReason;
        this.shipmentId = shipmentId;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.items = items;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
        this.history = history;
    }

    public static Order create(String orderNumber, UUID storeId, UUID warehouseId, List<OrderItem> items,
                               String idempotencyKey, String requestFingerprint, String actor, Instant now) {
        if (storeId == null || warehouseId == null) {
            throw new IllegalArgumentException("storeId and warehouseId are required");
        }
        List<OrderItem> normalized = normalize(items);
        Order order = new Order(UUID.randomUUID(), orderNumber, storeId, warehouseId, OrderStatus.PENDING, null, null, null,
                idempotencyKey, requestFingerprint, normalized, now, now, 0, new ArrayList<>());
        order.record(null, OrderStatus.PENDING, actor, "Order created", now);
        return order;
    }

    public static Order restore(UUID id, String orderNumber, UUID storeId, UUID warehouseId, OrderStatus status,
                                String failureReason, String cancellationReason, UUID shipmentId,
                                String idempotencyKey, String requestFingerprint, List<OrderItem> items,
                                Instant createdAt, Instant updatedAt, long version, List<StatusChange> history) {
        return new Order(id, orderNumber, storeId, warehouseId, status, failureReason, cancellationReason, shipmentId,
                idempotencyKey, requestFingerprint, List.copyOf(items), createdAt, updatedAt, version,
                new ArrayList<>(history));
    }

    private static List<OrderItem> normalize(List<OrderItem> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item");
        }
        if (items.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("An order can have at most " + MAX_ITEMS + " items");
        }
        Set<UUID> seen = new HashSet<>();
        List<OrderItem> result = new ArrayList<>();
        for (OrderItem item : items) {
            if (item.productId() == null || item.quantity() == null || item.unit() == null || item.unit().isBlank()) {
                throw new IllegalArgumentException("Each item requires productId, quantity and unit");
            }
            if (!seen.add(item.productId())) {
                throw new IllegalArgumentException("Duplicate product in order: " + item.productId());
            }
            if (item.quantity().signum() <= 0) {
                throw new IllegalArgumentException("Item quantity must be positive");
            }
            if (item.quantity().stripTrailingZeros().scale() > 3) {
                throw new IllegalArgumentException("Item quantity supports at most 3 decimal places");
            }
            result.add(new OrderItem(item.productId(), item.quantity().setScale(3), item.unit().trim()));
        }
        return Collections.unmodifiableList(result);
    }

    // ---------------------------------------------------------------- saga adimlari

    /** PENDING -> RESERVING_STOCK: saga basladi, stok rezervasyonu istendi. */
    public void startStockReservation(String actor, Instant now) {
        transition(OrderStatus.RESERVING_STOCK, actor, "Stock reservation requested", now);
    }

    /** RESERVING_STOCK -> CONFIRMED. */
    public void confirm(String actor, Instant now) {
        transition(OrderStatus.CONFIRMED, actor, "Stock reserved", now);
    }

    /** RESERVING_STOCK -> FAILED (rezervasyon is kurali nedeniyle basarisiz; compensation gerekmez). */
    public void failReservation(String reason, String detail, String actor, Instant now) {
        this.failureReason = reason;
        transition(OrderStatus.FAILED, actor, detail == null ? reason : reason + ": " + detail, now);
    }

    /**
     * Iptal ister. PENDING'de dogrudan CANCELLED; diger iptal edilebilir durumlarda CANCELLATION_PENDING
     * (stok serbest birakma onayi beklenir). Zaten iptal surecinde/iptal edilmisse idempotenttir.
     *
     * @return durum degistiyse true
     */
    public boolean requestCancellation(String reason, String actor, Instant now) {
        if (status == OrderStatus.CANCELLATION_PENDING || status == OrderStatus.CANCELLED) {
            return false;
        }
        if (!status.isCancellable()) {
            throw new OrderNotCancellableException(id, status);
        }
        this.cancellationReason = reason;
        OrderStatus target = status == OrderStatus.PENDING ? OrderStatus.CANCELLED : OrderStatus.CANCELLATION_PENDING;
        transition(target, actor, "Cancellation requested" + (reason == null ? "" : ": " + reason), now);
        return true;
    }

    /** CANCELLATION_PENDING -> CANCELLED (compensation onaylandi). */
    public void completeCancellation(String actor, Instant now) {
        transition(OrderStatus.CANCELLED, actor, "Stock released, cancellation completed", now);
    }

    /** CANCELLATION_PENDING -> FAILED (compensation tamamlanamadi; manuel mudahale gerekir). */
    public void failCompensation(String reason, String actor, Instant now) {
        this.failureReason = reason;
        transition(OrderStatus.FAILED, actor, "Compensation failed: " + reason, now);
    }

    /**
     * Sevkiyat/yerine getirme adimi basarisiz oldu (ornegin sevkiyat olusturulamadi): rezervasyonlari serbest birakmak
     * icin telafi baslatir. Kullanici iptalinden farki: telafi onaylaninca siparis CANCELLED degil FAILED olur.
     */
    public void requestCompensation(String failureReason, String actor, Instant now) {
        if (status != OrderStatus.RESERVING_STOCK && status != OrderStatus.CONFIRMED && status != OrderStatus.PREPARING) {
            throw new InvalidOrderTransitionException(id, status, OrderStatus.CANCELLATION_PENDING);
        }
        this.failureReason = failureReason;
        transition(OrderStatus.CANCELLATION_PENDING, actor, "Compensation started: " + failureReason, now);
    }

    /** CANCELLATION_PENDING -> FAILED: hata kaynakli telafi onaylandi (stok serbest birakildi). */
    public void completeCompensation(String actor, Instant now) {
        transition(OrderStatus.FAILED, actor, "Stock released after failure: " + failureReason, now);
    }

    /** true: iptal sureci bir kullanici iptali degil, hata kaynakli telafidir (sonuc FAILED). */
    public boolean isFailureCompensation() {
        return status == OrderStatus.CANCELLATION_PENDING && failureReason != null;
    }

    /** Planlanan sevkiyatin kimligini kaydeder (durum degistirmez). */
    public void attachShipment(UUID shipmentId, Instant now) {
        this.shipmentId = shipmentId;
        this.updatedAt = now;
    }

    // ---------------------------------------------------------------- operasyon adimlari

    public void startPreparation(String actor, Instant now) {
        transition(OrderStatus.PREPARING, actor, "Preparation started", now);
    }

    public void markReadyForShipment(String actor, Instant now) {
        transition(OrderStatus.READY_FOR_SHIPMENT, actor, "Ready for shipment", now);
    }

    /** Milestone 5'te Shipment event'iyle tetiklenir. */
    public void markShipped(String actor, Instant now) {
        transition(OrderStatus.SHIPPED, actor, "Shipment dispatched", now);
    }

    /** Milestone 5'te Shipment event'iyle tetiklenir. */
    public void markDelivered(String actor, Instant now) {
        transition(OrderStatus.DELIVERED, actor, "Delivered", now);
    }

    private void transition(OrderStatus to, String actor, String reason, Instant now) {
        if (!status.canTransitionTo(to)) {
            throw new InvalidOrderTransitionException(id, status, to);
        }
        OrderStatus from = status;
        this.status = to;
        record(from, to, actor, reason, now);
    }

    private void record(OrderStatus from, OrderStatus to, String actor, String reason, Instant now) {
        StatusChange change = new StatusChange(from, to, actor, reason, now);
        history.add(change);
        unsaved.add(change);
        this.updatedAt = now;
    }

    // ---------------------------------------------------------------- persistence yardimcilari

    /** Henuz kaydedilmemis gecisler. */
    public List<StatusChange> unsavedHistory() {
        return Collections.unmodifiableList(unsaved);
    }

    /** Kayit basarili oldu: bekleyen gecisler temizlenir, surum guncellenir. */
    public void markPersisted(long newVersion) {
        unsaved.clear();
        this.version = newVersion;
    }

    public BigDecimal totalQuantity() {
        return items.stream().map(OrderItem::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public UUID getId() { return id; }
    public String getOrderNumber() { return orderNumber; }
    public UUID getStoreId() { return storeId; }
    public UUID getWarehouseId() { return warehouseId; }
    public OrderStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
    public String getCancellationReason() { return cancellationReason; }
    public UUID getShipmentId() { return shipmentId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public List<OrderItem> getItems() { return items; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public List<StatusChange> getHistory() { return Collections.unmodifiableList(history); }
}
