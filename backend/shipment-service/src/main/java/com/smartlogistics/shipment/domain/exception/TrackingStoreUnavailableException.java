package com.smartlogistics.shipment.domain.exception;

/** MongoDB (esnek takip verisi) erisilemiyor. Sevkiyatin kendisi (PostgreSQL) etkilenmez. */
public class TrackingStoreUnavailableException extends RuntimeException {

    public TrackingStoreUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
