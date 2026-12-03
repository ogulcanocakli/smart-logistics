package com.smartlogistics.shipment.domain.model;

import com.smartlogistics.shipment.domain.exception.InvalidShipmentTransitionException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Shipment aggregate'i: durum gecisleri yalnizca bu sinifin metotlariyla ve durum makinesine uygun yapilir. */
public class Shipment {

    private final UUID id;
    private final String shipmentNumber;
    private final UUID orderId;
    private final String orderNumber;
    private final UUID warehouseId;
    private final UUID storeId;
    private final String destinationName;
    private final String destinationCity;
    private ShipmentStatus status;
    private String carrier;
    private String vehiclePlate;
    private String driverName;
    private Integer packageCount;
    private Instant dispatchedAt;
    private Instant deliveredAt;
    private String receivedBy;
    private String cancellationReason;
    private final List<ShipmentItem> items;
    private final Instant createdAt;
    private Instant updatedAt;
    private long version;
    private final List<StatusChange> history;
    private final List<StatusChange> unsaved = new ArrayList<>();

    private Shipment(UUID id, String shipmentNumber, UUID orderId, String orderNumber, UUID warehouseId, UUID storeId,
                     String destinationName, String destinationCity, ShipmentStatus status, String carrier,
                     String vehiclePlate, String driverName, Integer packageCount, Instant dispatchedAt,
                     Instant deliveredAt, String receivedBy, String cancellationReason, List<ShipmentItem> items,
                     Instant createdAt, Instant updatedAt, long version, List<StatusChange> history) {
        this.id = id;
        this.shipmentNumber = shipmentNumber;
        this.orderId = orderId;
        this.orderNumber = orderNumber;
        this.warehouseId = warehouseId;
        this.storeId = storeId;
        this.destinationName = destinationName;
        this.destinationCity = destinationCity;
        this.status = status;
        this.carrier = carrier;
        this.vehiclePlate = vehiclePlate;
        this.driverName = driverName;
        this.packageCount = packageCount;
        this.dispatchedAt = dispatchedAt;
        this.deliveredAt = deliveredAt;
        this.receivedBy = receivedBy;
        this.cancellationReason = cancellationReason;
        this.items = items;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
        this.history = history;
    }

    public static Shipment create(String shipmentNumber, UUID orderId, String orderNumber, UUID warehouseId,
                                  UUID storeId, String destinationName, String destinationCity,
                                  List<ShipmentItem> items, String actor, Instant now) {
        if (orderId == null || warehouseId == null) {
            throw new IllegalArgumentException("orderId and warehouseId are required");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("A shipment needs at least one item");
        }
        for (ShipmentItem item : items) {
            if (item.productId() == null || item.quantity() == null || item.quantity().signum() <= 0
                    || item.unit() == null || item.unit().isBlank()) {
                throw new IllegalArgumentException("Each shipment item requires productId, positive quantity and unit");
            }
        }
        Shipment s = new Shipment(UUID.randomUUID(), shipmentNumber, orderId, orderNumber, warehouseId, storeId,
                destinationName, destinationCity, ShipmentStatus.CREATED, null, null, null, null, null, null, null,
                null, List.copyOf(items), now, now, 0, new ArrayList<>());
        s.record(null, ShipmentStatus.CREATED, actor, "Shipment planned for order " + orderNumber, now);
        return s;
    }

    public static Shipment restore(UUID id, String shipmentNumber, UUID orderId, String orderNumber, UUID warehouseId,
                                   UUID storeId, String destinationName, String destinationCity,
                                   ShipmentStatus status, String carrier, String vehiclePlate, String driverName,
                                   Integer packageCount, Instant dispatchedAt, Instant deliveredAt, String receivedBy,
                                   String cancellationReason, List<ShipmentItem> items, Instant createdAt,
                                   Instant updatedAt, long version, List<StatusChange> history) {
        return new Shipment(id, shipmentNumber, orderId, orderNumber, warehouseId, storeId, destinationName,
                destinationCity, status, carrier, vehiclePlate, driverName, packageCount, dispatchedAt, deliveredAt,
                receivedBy, cancellationReason, List.copyOf(items), createdAt, updatedAt, version,
                new ArrayList<>(history));
    }

    // ---------------------------------------------------------------- gecisler

    /** CREATED -> READY: siparis hazirlandi, sevke hazir. */
    public void markReady(String actor, Instant now) {
        transition(ShipmentStatus.READY, actor, "Order prepared, ready for dispatch", now);
    }

    /** READY -> DISPATCHED: tasiyici bilgileriyle depodan cikti (tasiyici/arac simulasyondur). */
    public void dispatch(String carrier, String vehiclePlate, String driverName, Integer packageCount, String actor,
                         Instant now) {
        String c = require(carrier, "carrier");
        String plate = require(vehiclePlate, "vehiclePlate");
        if (packageCount != null && packageCount < 1) {
            throw new IllegalArgumentException("packageCount must be at least 1");
        }
        transition(ShipmentStatus.DISPATCHED, actor, "Dispatched with " + c + " (" + plate + ")", now);
        this.carrier = c;
        this.vehiclePlate = plate;
        this.driverName = driverName == null || driverName.isBlank() ? null : driverName.trim();
        this.packageCount = packageCount;
        this.dispatchedAt = now;
    }

    /** DISPATCHED -> DELIVERED. */
    public void deliver(String receivedBy, String actor, Instant now) {
        String receiver = require(receivedBy, "receivedBy");
        transition(ShipmentStatus.DELIVERED, actor, "Delivered, received by " + receiver, now);
        this.receivedBy = receiver;
        this.deliveredAt = now;
    }

    /** CREATED/READY -> CANCELLED. */
    public void cancel(String reason, String actor, Instant now) {
        transition(ShipmentStatus.CANCELLED, actor, reason == null || reason.isBlank() ? "Cancelled" : "Cancelled: " + reason, now);
        this.cancellationReason = reason == null || reason.isBlank() ? null : reason.trim();
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private void transition(ShipmentStatus to, String actor, String reason, Instant now) {
        if (!status.canTransitionTo(to)) {
            throw new InvalidShipmentTransitionException(id, status, to);
        }
        ShipmentStatus from = status;
        this.status = to;
        record(from, to, actor, reason, now);
    }

    private void record(ShipmentStatus from, ShipmentStatus to, String actor, String reason, Instant now) {
        StatusChange change = new StatusChange(from, to, actor, reason, now);
        history.add(change);
        unsaved.add(change);
        this.updatedAt = now;
    }

    public List<StatusChange> unsavedHistory() {
        return Collections.unmodifiableList(unsaved);
    }

    public void markPersisted(long newVersion) {
        unsaved.clear();
        this.version = newVersion;
    }

    public BigDecimal totalQuantity() {
        return items.stream().map(ShipmentItem::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public UUID getId() { return id; }
    public String getShipmentNumber() { return shipmentNumber; }
    public UUID getOrderId() { return orderId; }
    public String getOrderNumber() { return orderNumber; }
    public UUID getWarehouseId() { return warehouseId; }
    public UUID getStoreId() { return storeId; }
    public String getDestinationName() { return destinationName; }
    public String getDestinationCity() { return destinationCity; }
    public ShipmentStatus getStatus() { return status; }
    public String getCarrier() { return carrier; }
    public String getVehiclePlate() { return vehiclePlate; }
    public String getDriverName() { return driverName; }
    public Integer getPackageCount() { return packageCount; }
    public Instant getDispatchedAt() { return dispatchedAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public String getReceivedBy() { return receivedBy; }
    public String getCancellationReason() { return cancellationReason; }
    public List<ShipmentItem> getItems() { return items; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public List<StatusChange> getHistory() { return Collections.unmodifiableList(history); }
}
