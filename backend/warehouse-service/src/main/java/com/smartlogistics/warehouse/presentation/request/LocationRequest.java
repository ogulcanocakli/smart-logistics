package com.smartlogistics.warehouse.presentation.request;

import com.smartlogistics.warehouse.application.command.LocationCommand;
import com.smartlogistics.warehouse.domain.model.LocationType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LocationRequest(
        @NotBlank @Size(max = 32) String code,
        @Size(max = 64) String zone,
        @NotNull LocationType type) {

    public LocationCommand toCommand() {
        return new LocationCommand(code, zone, type);
    }
}
