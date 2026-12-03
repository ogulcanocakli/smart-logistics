package com.smartlogistics.shipment.application.command;

public record DispatchCommand(String carrier, String vehiclePlate, String driverName, Integer packageCount) {
}
