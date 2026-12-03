package com.smartlogistics.inventory.presentation.response;

import com.smartlogistics.inventory.domain.model.StockItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StockItemResponse(UUID id, UUID warehouseId, UUID productId, BigDecimal onHandQuantity,
                                BigDecimal reservedQuantity, BigDecimal availableQuantity, long version,
                                Instant updatedAt) {

    public static StockItemResponse from(StockItem s) {
        return new StockItemResponse(s.id(), s.warehouseId(), s.productId(), s.onHandQuantity(),
                s.reservedQuantity(), s.availableQuantity(), s.version(), s.updatedAt());
    }
}
