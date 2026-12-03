package com.smartlogistics.order.domain.exception;

import java.util.UUID;

/** Sevkiyat henuz planlanmadigi icin hazirlik baslatilamaz. */
public class ShipmentNotReadyException extends RuntimeException {

    public ShipmentNotReadyException(UUID orderId) {
        super("Order " + orderId + " cannot start preparation: its shipment is still being planned");
    }
}
