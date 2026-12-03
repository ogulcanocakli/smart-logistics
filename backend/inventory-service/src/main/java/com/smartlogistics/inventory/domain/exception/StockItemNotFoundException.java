package com.smartlogistics.inventory.domain.exception;

import java.util.UUID;

public class StockItemNotFoundException extends RuntimeException {

    public StockItemNotFoundException(UUID warehouseId, UUID productId) {
        super("No stock record for product " + productId + " in warehouse " + warehouseId);
    }
}
