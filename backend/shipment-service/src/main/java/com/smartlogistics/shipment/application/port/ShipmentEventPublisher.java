package com.smartlogistics.shipment.application.port;

import com.smartlogistics.shipment.domain.model.Shipment;

import java.util.UUID;

/**
 * Sevkiyat domain event'lerini yayinlar. Cagri, durum degisikligini yapan transaction icinde olmalidir
 * (Transactional Outbox): commit olursa event garanti yayinlanir, rollback olursa hic olusmaz.
 */
public interface ShipmentEventPublisher {

    /** Siparis icin sevkiyat planlandi (veya zaten planliydi: saga'nin takilmamasi icin yeniden duyurulur). */
    void shipmentCreated(Shipment shipment);

    /** Sevkiyat is kurali nedeniyle olusturulamadi; teknik hata degil, saga sonucudur. */
    void shipmentCreationFailed(UUID orderId, String reason, String detail);

    void shipmentDispatched(Shipment shipment);

    void shipmentDelivered(Shipment shipment);

    void shipmentCancelled(Shipment shipment, String reason);
}
