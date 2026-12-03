package com.smartlogistics.shipment.presentation.request;

import com.smartlogistics.shipment.application.command.DispatchCommand;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Tasiyici ve arac bilgileri simulasyondur. */
public record DispatchRequest(
        @NotBlank @Size(max = 100) String carrier,
        @NotBlank @Size(max = 32) String vehiclePlate,
        @Size(max = 100) String driverName,
        @Min(1) Integer packageCount) {

    public DispatchCommand toCommand() {
        return new DispatchCommand(carrier, vehiclePlate, driverName, packageCount);
    }
}
