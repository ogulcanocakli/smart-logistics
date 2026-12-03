package com.smartlogistics.inventory.application.command;

import com.smartlogistics.inventory.domain.model.MovementType;

import java.math.BigDecimal;
import java.util.UUID;

public record AdjustStockCommand(UUID warehouseId, UUID productId, MovementType type, BigDecimal quantity,
                                 String reason, UUID referenceId, String idempotencyKey) {
}
