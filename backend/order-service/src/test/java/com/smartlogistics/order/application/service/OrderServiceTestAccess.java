package com.smartlogistics.order.application.service;

import com.smartlogistics.order.domain.model.OrderItem;

import java.util.List;
import java.util.UUID;

/** Paket-ozel fingerprint metoduna test erisimi. */
public final class OrderServiceTestAccess {

    private OrderServiceTestAccess() {
    }

    public static String fingerprint(UUID storeId, UUID warehouseId, List<OrderItem> items) {
        return OrderService.fingerprint(storeId, warehouseId, items);
    }
}
