package com.smartlogistics.order.presentation.response;

import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(UUID id, String orderNumber, UUID storeId, UUID warehouseId, OrderStatus status,
                            UUID shipmentId, String failureReason, String cancellationReason, List<Item> items,
                            Instant createdAt, Instant updatedAt, long version) {

    public record Item(UUID productId, BigDecimal quantity, String unit) {
    }

    public static OrderResponse from(Order o) {
        return new OrderResponse(o.getId(), o.getOrderNumber(), o.getStoreId(), o.getWarehouseId(), o.getStatus(),
                o.getShipmentId(), o.getFailureReason(), o.getCancellationReason(),
                o.getItems().stream().map(i -> new Item(i.productId(), i.quantity(), i.unit())).toList(),
                o.getCreatedAt(), o.getUpdatedAt(), o.getVersion());
    }
}
