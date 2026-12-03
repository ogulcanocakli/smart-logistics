package com.smartlogistics.inventory.presentation.response;

import com.smartlogistics.inventory.domain.model.ReservationStatus;
import com.smartlogistics.inventory.domain.model.StockReservation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(UUID id, UUID orderId, UUID warehouseId, UUID productId, BigDecimal quantity,
                                  ReservationStatus status, Instant createdAt, Instant updatedAt) {

    public static ReservationResponse from(StockReservation r) {
        return new ReservationResponse(r.id(), r.orderId(), r.warehouseId(), r.productId(), r.quantity(),
                r.status(), r.createdAt(), r.updatedAt());
    }
}
