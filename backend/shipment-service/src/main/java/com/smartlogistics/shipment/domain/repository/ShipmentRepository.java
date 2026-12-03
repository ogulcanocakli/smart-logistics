package com.smartlogistics.shipment.domain.repository;

import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ShipmentRepository {

    /** Sevkiyati, kalemlerini ve ilk durum gecmisini kaydeder. order_id benzersizligi ihlalinde DuplicateKeyException. */
    void insert(Shipment shipment);

    /** Surum kontrollu; cakismada OptimisticLockingFailureException (lost update yok). */
    void update(Shipment shipment);

    Optional<Shipment> findById(UUID id);

    Optional<Shipment> findByOrderId(UUID orderId);

    PageResult<Shipment> search(ShipmentStatus status, UUID orderId, UUID storeId, PageQuery pageQuery);

    /** SHP-yyyyMMdd-000001 bicimli, veritabani sequence'ine dayali sevkiyat numarasi. */
    String nextShipmentNumber(Instant now);
}
