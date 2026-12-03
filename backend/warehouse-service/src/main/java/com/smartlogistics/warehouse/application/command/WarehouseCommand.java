package com.smartlogistics.warehouse.application.command;

import com.smartlogistics.warehouse.domain.model.WarehouseStatus;

import java.math.BigDecimal;

public record WarehouseCommand(String code, String name, String addressLine, String city, String country,
                               WarehouseStatus status, BigDecimal capacityM3) {
}
