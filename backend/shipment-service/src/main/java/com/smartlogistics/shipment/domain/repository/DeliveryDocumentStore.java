package com.smartlogistics.shipment.domain.repository;

import com.smartlogistics.shipment.domain.model.DeliveryDocument;

import java.util.Optional;
import java.util.UUID;

/** Teslimat belgeleri (MongoDB). save() sevkiyat id'sine gore idempotent upsert yapar. */
public interface DeliveryDocumentStore {

    void save(DeliveryDocument document);

    Optional<DeliveryDocument> find(UUID shipmentId);
}
