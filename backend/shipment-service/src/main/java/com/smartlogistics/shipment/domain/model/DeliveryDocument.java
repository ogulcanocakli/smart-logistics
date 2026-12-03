package com.smartlogistics.shipment.domain.model;

import java.time.Instant;
import java.util.UUID;

/** Teslimat belgesi (MongoDB): teslim alan kisi ve not. Yalnizca sevkiyat DELIVERED ise gecerlidir. */
public record DeliveryDocument(UUID shipmentId, UUID orderId, String receivedBy, String notes, Instant deliveredAt,
                               Instant createdAt) {
}
