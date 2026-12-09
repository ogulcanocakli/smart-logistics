package com.smartlogistics.search.presentation.response;

import java.time.Instant;
import java.util.List;

public record OrderHit(String orderId, String orderNumber, String status, String storeId, String storeCode,
                       String storeName, String storeCity, String warehouseId, String shipmentId, Integer itemCount,
                       Double totalQuantity, List<Item> items, String reason, Instant createdAt) {

    public record Item(String productId, Double quantity, String unit) {
    }
}
