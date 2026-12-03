package com.smartlogistics.inventory.application.command;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ReserveStockCommand(UUID orderId, UUID warehouseId, List<Line> lines) {

    public record Line(UUID productId, BigDecimal quantity) {
    }
}
