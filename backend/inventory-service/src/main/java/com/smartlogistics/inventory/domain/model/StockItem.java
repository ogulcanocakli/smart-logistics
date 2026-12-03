package com.smartlogistics.inventory.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Depo + urun bazinda stok bakiyesi. available = onHand - reserved. */
public record StockItem(UUID id, UUID warehouseId, UUID productId, BigDecimal onHandQuantity,
                        BigDecimal reservedQuantity, long version, Instant createdAt, Instant updatedAt) {

    public BigDecimal availableQuantity() {
        return onHandQuantity.subtract(reservedQuantity);
    }
}
