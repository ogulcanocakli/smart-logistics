package com.smartlogistics.warehouse.presentation.response;

import com.smartlogistics.warehouse.domain.model.LocationType;
import com.smartlogistics.warehouse.domain.model.WarehouseLocation;

import java.time.Instant;
import java.util.UUID;

public record LocationResponse(UUID id, UUID warehouseId, String code, String zone, LocationType type,
                               boolean active, Instant createdAt) {

    public static LocationResponse from(WarehouseLocation l) {
        return new LocationResponse(l.getId(), l.getWarehouseId(), l.getCode(), l.getZone(), l.getType(),
                l.isActive(), l.getCreatedAt());
    }
}
