package com.smartlogistics.shipment.domain.model;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Sevkiyat durum makinesi. CREATED (planlandi) -> READY (siparis hazirlandi) -> DISPATCHED (depodan cikti) ->
 * DELIVERED. CREATED/READY'den iptal edilebilir; sevk edilmis sevkiyat iptal edilemez.
 */
public enum ShipmentStatus {
    CREATED, READY, DISPATCHED, DELIVERED, CANCELLED;

    private static final Map<ShipmentStatus, Set<ShipmentStatus>> ALLOWED = new EnumMap<>(ShipmentStatus.class);

    static {
        ALLOWED.put(CREATED, EnumSet.of(READY, CANCELLED));
        ALLOWED.put(READY, EnumSet.of(DISPATCHED, CANCELLED));
        ALLOWED.put(DISPATCHED, EnumSet.of(DELIVERED));
        ALLOWED.put(DELIVERED, EnumSet.noneOf(ShipmentStatus.class));
        ALLOWED.put(CANCELLED, EnumSet.noneOf(ShipmentStatus.class));
    }

    public boolean canTransitionTo(ShipmentStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    public Set<ShipmentStatus> allowedNext() {
        Set<ShipmentStatus> next = EnumSet.noneOf(ShipmentStatus.class);
        next.addAll(ALLOWED.get(this));
        return next;
    }

    public boolean isTerminal() {
        return ALLOWED.get(this).isEmpty();
    }

    /** Henuz depodan cikmamis: Order iptali bu sevkiyati iptal edebilir. */
    public boolean isCancellable() {
        return this == CREATED || this == READY;
    }
}
