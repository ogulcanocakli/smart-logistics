package com.smartlogistics.warehouse.presentation.request;

import com.smartlogistics.warehouse.application.command.WarehouseCommand;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record WarehouseRequest(
        @NotBlank @Size(max = 32) String code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 300) String addressLine,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 100) String country,
        WarehouseStatus status,
        @DecimalMin("0.0") BigDecimal capacityM3) {

    public WarehouseCommand toCommand() {
        return new WarehouseCommand(code, name, addressLine, city, country, status, capacityM3);
    }
}
