package com.smartlogistics.order.application.command;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderCommand(UUID storeId, UUID warehouseId, List<Line> lines, String idempotencyKey) {

    public record Line(UUID productId, BigDecimal quantity, String unit) {
    }
}
