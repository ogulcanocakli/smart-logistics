package com.smartlogistics.inventory.domain.exception;

import java.math.BigDecimal;
import java.util.UUID;

public class InsufficientStockException extends RuntimeException {

    private final UUID warehouseId;
    private final UUID productId;
    private final BigDecimal requested;
    private final BigDecimal available;

    public InsufficientStockException(UUID warehouseId, UUID productId, BigDecimal requested, BigDecimal available) {
        super("Insufficient stock for product " + productId + " in warehouse " + warehouseId
                + ": requested " + requested + ", available " + available);
        this.warehouseId = warehouseId;
        this.productId = productId;
        this.requested = requested;
        this.available = available;
    }

    public UUID getWarehouseId() { return warehouseId; }
    public UUID getProductId() { return productId; }
    public BigDecimal getRequested() { return requested; }
    public BigDecimal getAvailable() { return available; }
}
