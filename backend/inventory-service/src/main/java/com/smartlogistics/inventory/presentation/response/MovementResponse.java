package com.smartlogistics.inventory.presentation.response;

import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.inventory.domain.model.StockMovement;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MovementResponse(UUID id, UUID warehouseId, UUID productId, MovementType type, BigDecimal quantity,
                               BigDecimal onHandDelta, BigDecimal reservedDelta, UUID referenceId, String reason,
                               Instant createdAt) {

    public static MovementResponse from(StockMovement m) {
        return new MovementResponse(m.id(), m.warehouseId(), m.productId(), m.type(), m.quantity(),
                m.onHandDelta(), m.reservedDelta(), m.referenceId(), m.reason(), m.createdAt());
    }
}
