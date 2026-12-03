package com.smartlogistics.shipment.domain.exception;

import com.smartlogistics.shipment.domain.model.ShipmentStatus;

import java.util.UUID;

/** Takip noktasi yalnizca yoldaki (DISPATCHED) sevkiyata eklenebilir. */
public class ShipmentNotInTransitException extends RuntimeException {

    public ShipmentNotInTransitException(UUID shipmentId, ShipmentStatus status) {
        super("Tracking points can only be added while shipment " + shipmentId + " is DISPATCHED (status: " + status + ")");
    }
}
