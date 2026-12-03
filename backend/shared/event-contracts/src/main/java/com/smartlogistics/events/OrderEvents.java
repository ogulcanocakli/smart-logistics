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

    /**
     * Stok rezerve edildi, siparis onaylandi. Shipment Service bunu tuketip sevkiyat planlar (komut adli bir
     * "ShipmentRequested" event'i yoktur; talep bu event'in kendisidir). Teslimat noktasi ve kalemler Shipment'in
     * baska servise gitmeden sevkiyati olusturabilmesi icin tasinir.
     *
     * <p>Surum notu: storeId/storeCode/storeName/storeCity/items alanlari v1'e SONRADAN eklenen opsiyonel alanlardir
     * (geriye uyumlu degisiklik); eski tuketiciler yok sayar, yeni alanlari bekleyen tuketici eksikse null gorur.
     */
    public record OrderConfirmed(UUID orderId, String orderNumber, UUID warehouseId, UUID storeId, String storeCode,
                                 String storeName, String storeCity, List<OrderItem> items) {
    }

    /** Depo operatoru siparisi hazirladi (READY_FOR_SHIPMENT). Shipment bunu tuketip sevkiyati sevke hazir isaretler. */
    public record OrderReadyForShipment(UUID orderId, String orderNumber, UUID shipmentId) {
    }

    /*
     * Surum notu (OrderShipped, OrderDelivered, OrderFailed, OrderCancelled): storeId v1'e SONRADAN eklenen opsiyonel
     * alandir (Notification Service magaza bazli abonelik icin kullanir). Eski mesajlarda null gelir.
     */

    /** Sevkiyat depodan cikti (Shipment'in ShipmentDispatched event'inden turetilir). */
    public record OrderShipped(UUID orderId, String orderNumber, UUID shipmentId, UUID storeId) {
    }

    /** Siparis teslim edildi (Shipment'in ShipmentDelivered event'inden turetilir). */
    public record OrderDelivered(UUID orderId, String orderNumber, UUID shipmentId, UUID storeId) {
    }

    /** Siparis basarisiz oldu (ornegin stok yetersiz). Rezervasyon olusmadigi icin compensation gerekmez. */
    public record OrderFailed(UUID orderId, String orderNumber, String reason, String detail, UUID storeId) {
    }

    /**
     * Iptal baslatildi: rezervasyonlar serbest birakilmali (compensation talebi). Inventory bunu tuketip
     * serbest birakir ve {@code InventoryReleased} ile onaylar.
     */
    public record OrderCancellationRequested(UUID orderId, UUID warehouseId, String reason, String requestedBy) {
    }

    /** Iptal tamamlandi (compensation onaylandi). */
    public record OrderCancelled(UUID orderId, String orderNumber, String reason, UUID storeId) {
    }
}
