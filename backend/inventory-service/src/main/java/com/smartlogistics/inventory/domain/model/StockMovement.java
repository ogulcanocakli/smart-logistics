package com.smartlogistics.inventory.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Degistirilemez defter kaydi. quantity her zaman pozitif buyukluktur; yon on_hand_delta / reserved_delta ile
 * isaretli olarak tutulur, boylece SUM(delta) = bakiye dogrulanabilir.
 */
public record StockMovement(UUID id, UUID warehouseId, UUID productId, MovementType type, BigDecimal quantity,
                            BigDecimal onHandDelta, BigDecimal reservedDelta, UUID referenceId, String reason,
                            String idempotencyKey, Instant createdAt) {

    public static StockMovement reservation(UUID warehouseId, UUID productId, BigDecimal quantity, UUID orderId,
                                            Instant now) {
        return new StockMovement(UUID.randomUUID(), warehouseId, productId, MovementType.RESERVATION, quantity,
                BigDecimal.ZERO, quantity, orderId, null, null, now);
    }

    public static StockMovement release(UUID warehouseId, UUID productId, BigDecimal quantity, UUID orderId,
                                        Instant now) {
        return new StockMovement(UUID.randomUUID(), warehouseId, productId, MovementType.RELEASE, quantity,
                BigDecimal.ZERO, quantity.negate(), orderId, null, null, now);
    }
}
