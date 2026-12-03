package com.smartlogistics.warehouse.application.command;

import com.smartlogistics.warehouse.domain.model.LocationType;

public record LocationCommand(String code, String zone, LocationType type) {
}
