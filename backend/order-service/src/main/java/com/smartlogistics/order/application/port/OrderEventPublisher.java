package com.smartlogistics.order.application.port;

import com.smartlogistics.order.domain.model.Order;

/**
 * Siparis domain event'lerini yayinlar. Cagri, durum degisikligini yapan transaction icinde olmalidir
 * (Transactional Outbox): commit olursa event garanti yayinlanir, rollback olursa hic olusmaz.
 */
public interface OrderEventPublisher {

    /** Saga basladi: Inventory'den stok rezervasyonu istenir. */
    void orderCreated(Order order);

    void orderConfirmed(Order order);

    void orderFailed(Order order, String reason, String detail);

    /** Compensation talebi: Inventory rezervasyonlari serbest birakmali ve InventoryReleased ile onaylamali. */
    void cancellationRequested(Order order, String reason, String requestedBy);

    void orderCancelled(Order order);
}
