package com.smartlogistics.events;

import java.time.Instant;
import java.util.UUID;

/**
 * shipment.events payload'lari. aggregate = Shipment, partition key = shipmentId
 * (ShipmentCreationFailed hariç: sevkiyat olusmadigi icin key = orderId).
 */
public final class ShipmentEvents {

    private ShipmentEvents() {
    }

    /** Siparis icin sevkiyat planlandi. Order saga'si FULFILLMENT adimina gecer. */
    public record ShipmentCreated(UUID shipmentId, String shipmentNumber, UUID orderId, UUID warehouseId) {
    }

    /** Sevkiyat is kurali nedeniyle olusturulamadi (teknik hata degil; saga sonucudur). Order compensation baslatir. */
    public record ShipmentCreationFailed(UUID orderId, String reason, String detail) {
    }

    public record ShipmentDispatched(UUID shipmentId, UUID orderId, String carrier, String vehiclePlate,
                                     Integer packageCount, Instant dispatchedAt) {
    }

    public record ShipmentDelivered(UUID shipmentId, UUID orderId, String receivedBy, Instant deliveredAt) {
    }

    /** Sevkiyat iptal edildi (siparis iptali/compensation). Henuz sevk edilmemis sevkiyatlar iptal edilebilir. */
    public record ShipmentCancelled(UUID shipmentId, UUID orderId, String reason) {
    }
}
