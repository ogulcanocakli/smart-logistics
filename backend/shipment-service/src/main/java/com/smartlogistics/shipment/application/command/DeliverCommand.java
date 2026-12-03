package com.smartlogistics.shipment.application.command;

public record DeliverCommand(String receivedBy, String notes) {
}
