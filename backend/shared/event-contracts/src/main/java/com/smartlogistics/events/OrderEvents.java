package com.smartlogistics.events;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** order.events payload'lari. aggregate = Order, partition key = orderId (siparis bazinda sira korunur). */
public final class OrderEvents {

    private OrderEvents() {
    }

    public record OrderItem(UUID productId, BigDecimal quantity, String unit) {
    }

    /** Siparis olusturuldu ve stok rezervasyonu istendi (saga basladi). Inventory bunu tuketip rezerve eder. */
    public record OrderCreated(UUID orderId, String orderNumber, UUID storeId, UUID warehouseId,
                               List<OrderItem> items) {
    }

    /** Stok rezerve edildi, siparis onaylandi. (Shipment Service Milestone 5'te bunu kullanir.) */
    public record OrderConfirmed(UUID orderId, String orderNumber, UUID warehouseId) {
    }

    /** Siparis basarisiz oldu (ornegin stok yetersiz). Rezervasyon olusmadigi icin compensation gerekmez. */
    public record OrderFailed(UUID orderId, String orderNumber, String reason, String detail) {
    }

    /**
     * Iptal baslatildi: rezervasyonlar serbest birakilmali (compensation talebi). Inventory bunu tuketip
     * serbest birakir ve {@code InventoryReleased} ile onaylar.
     */
    public record OrderCancellationRequested(UUID orderId, UUID warehouseId, String reason, String requestedBy) {
    }

    /** Iptal tamamlandi (compensation onaylandi). */
    public record OrderCancelled(UUID orderId, String orderNumber, String reason) {
    }
}
