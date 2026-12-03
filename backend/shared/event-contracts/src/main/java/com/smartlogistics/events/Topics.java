package com.smartlogistics.events;

/** Kafka topic adlari. Domain bazli topic; event turu envelope'taki eventType alanindadir. */
public final class Topics {

    public static final String PRODUCT_EVENTS = "product.events";
    public static final String WAREHOUSE_EVENTS = "warehouse.events";
    public static final String ORDER_EVENTS = "order.events";
    public static final String INVENTORY_EVENTS = "inventory.events";
    public static final String SHIPMENT_EVENTS = "shipment.events";

    /** Dead-letter topic soneki: {@code <topic>.DLT}. */
    public static final String DLT_SUFFIX = ".DLT";

    private Topics() {
    }
}
