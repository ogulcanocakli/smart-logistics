package com.smartlogistics.order.domain.model;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Siparis durum makinesi (blueprint 9.3). Gecisler acik bir tabloyla kontrol edilir.
 *
 * <p>Blueprint diyagramina tek ekleme: {@code RESERVING_STOCK -> CANCELLATION_PENDING}. Rezervasyon sonuclanmadan
 * iptal (veya zaman asimi) gelebilir; rezervasyon yarismasini ayni siparisin event sirasi cozer (ADR-007).
 */
public enum OrderStatus {
    PENDING, RESERVING_STOCK, CONFIRMED, PREPARING, READY_FOR_SHIPMENT, SHIPPED, DELIVERED,
    CANCELLATION_PENDING, CANCELLED, FAILED;

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED.put(PENDING, EnumSet.of(RESERVING_STOCK, CANCELLED));
        ALLOWED.put(RESERVING_STOCK, EnumSet.of(CONFIRMED, FAILED, CANCELLATION_PENDING));
        ALLOWED.put(CONFIRMED, EnumSet.of(PREPARING, CANCELLATION_PENDING));
        ALLOWED.put(PREPARING, EnumSet.of(READY_FOR_SHIPMENT, CANCELLATION_PENDING));
        ALLOWED.put(READY_FOR_SHIPMENT, EnumSet.of(SHIPPED));
        ALLOWED.put(SHIPPED, EnumSet.of(DELIVERED));
        ALLOWED.put(CANCELLATION_PENDING, EnumSet.of(CANCELLED, FAILED));
        ALLOWED.put(DELIVERED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(CANCELLED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(FAILED, EnumSet.noneOf(OrderStatus.class));
    }

    public boolean canTransitionTo(OrderStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    public Set<OrderStatus> allowedNext() {
        return EnumSet.copyOf(ALLOWED.get(this).isEmpty() ? EnumSet.noneOf(OrderStatus.class) : ALLOWED.get(this));
    }

    public boolean isTerminal() {
        return ALLOWED.get(this).isEmpty();
    }

    /** Sevkiyat basladiktan sonra iptal edilemez (ayri iade/geri donus sureci gerekir). */
    public boolean isCancellable() {
        return this == PENDING || this == RESERVING_STOCK || this == CONFIRMED || this == PREPARING;
    }
}
