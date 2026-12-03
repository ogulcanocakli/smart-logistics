package com.smartlogistics.events;

/** InventoryReservationFailed.reason degerleri. Tuketici bilinmeyen degere dayanikli olmalidir. */
public final class ReservationFailureReasons {

    public static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";
    public static final String WAREHOUSE_NOT_OPERATIONAL = "WAREHOUSE_NOT_OPERATIONAL";
    public static final String PRODUCT_INACTIVE = "PRODUCT_INACTIVE";
    public static final String INVALID_ORDER = "INVALID_ORDER";

    private ReservationFailureReasons() {
    }
}
