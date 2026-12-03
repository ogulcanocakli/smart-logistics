package com.smartlogistics.events;

import java.util.UUID;

public final class WarehouseEvents {

    private WarehouseEvents() {
    }

    public record WarehouseCreated(UUID warehouseId, String code, String name, String city, String country,
                                   String status) {
    }

    /** Guncel depo goruntusunun tamamini tasir (delta degil). */
    public record WarehouseUpdated(UUID warehouseId, String code, String name, String city, String country,
                                   String status) {
    }
}
