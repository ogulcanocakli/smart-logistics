package com.smartlogistics.inventory.domain.repository;

import com.smartlogistics.inventory.domain.model.StockReservation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockReservationRepository {

    /** (order, warehouse, product) benzersizligi ihlal edilirse DuplicateKeyException firlatir. */
    void insert(StockReservation reservation);

    Optional<StockReservation> findById(UUID id);

    List<StockReservation> findByOrderId(UUID orderId);

    List<StockReservation> findByOrderIdAndWarehouseId(UUID orderId, UUID warehouseId);

    /** ACTIVE -> RELEASED gecisini atomik yapar; gecisi bu cagri yaptiysa true. */
    boolean markReleased(UUID id, Instant now);
}
