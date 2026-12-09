package com.smartlogistics.search.presentation.response;

import java.time.Instant;

public record ShipmentHit(String shipmentId, String shipmentNumber, String orderId, String orderNumber,
                          String warehouseId, String storeId, String status, String carrier, String vehiclePlate,
                          Integer packageCount, String receivedBy, String cancellationReason, Instant createdAt,
                          Instant dispatchedAt, Instant deliveredAt) {
}
