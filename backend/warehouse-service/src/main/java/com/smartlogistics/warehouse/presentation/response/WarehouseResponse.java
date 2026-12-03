package com.smartlogistics.warehouse.presentation.response;

import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record WarehouseResponse(UUID id, String code, String name, String addressLine, String city,
                                String country, WarehouseStatus status, BigDecimal capacityM3,
                                Instant createdAt, Instant updatedAt, Long version) {

    public static WarehouseResponse from(Warehouse w) {
        return new WarehouseResponse(w.getId(), w.getCode(), w.getName(), w.getAddressLine(), w.getCity(),
                w.getCountry(), w.getStatus(), w.getCapacityM3(), w.getCreatedAt(), w.getUpdatedAt(),
                w.getVersion());
    }
}
