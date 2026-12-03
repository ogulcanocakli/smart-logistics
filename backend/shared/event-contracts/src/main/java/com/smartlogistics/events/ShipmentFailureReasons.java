package com.smartlogistics.events;

/** ShipmentCreationFailed.reason degerleri. Tuketici bilinmeyen degere dayanikli olmalidir. */
public final class ShipmentFailureReasons {

    /** Sevkiyatin toplam miktari tasima kapasitesini asiyor. */
    public static final String CAPACITY_EXCEEDED = "CAPACITY_EXCEEDED";
    public static final String INVALID_REQUEST = "INVALID_REQUEST";

    private ShipmentFailureReasons() {
    }
}
