package com.smartlogistics.inventory.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StockReservation(UUID id, UUID orderId, UUID warehouseId, UUID productId, BigDecimal quantity,
                               ReservationStatus status, Instant createdAt, Instant updatedAt) {
}
