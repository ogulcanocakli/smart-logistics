package com.smartlogistics.shipment.domain.exception;

import com.smartlogistics.shipment.domain.model.ShipmentStatus;

import java.util.UUID;

public class InvalidShipmentTransitionException extends RuntimeException {

    private final ShipmentStatus from;
    private final ShipmentStatus to;

    public InvalidShipmentTransitionException(UUID shipmentId, ShipmentStatus from, ShipmentStatus to) {
        super("Shipment " + shipmentId + " cannot move from " + from + " to " + to
                + (to == ShipmentStatus.DISPATCHED && from == ShipmentStatus.CREATED
                ? " (the order has not been prepared yet)" : ""));
        this.from = from;
        this.to = to;
    }

    public ShipmentStatus getFrom() { return from; }
    public ShipmentStatus getTo() { return to; }
}
