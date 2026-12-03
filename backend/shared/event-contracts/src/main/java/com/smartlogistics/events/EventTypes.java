package com.smartlogistics.events;

/** Event turu adlari (gecmis zaman) ve sozlesme surumleri. */
public final class EventTypes {

    /** Tum event'lerin mevcut payload surumu. Breaking change'de ilgili event icin yeni sabit eklenir. */
    public static final int V1 = 1;

    public static final String PRODUCT_CREATED = "ProductCreated";
    public static final String PRODUCT_UPDATED = "ProductUpdated";
    public static final String PRODUCT_DEACTIVATED = "ProductDeactivated";

    public static final String WAREHOUSE_CREATED = "WarehouseCreated";
    public static final String WAREHOUSE_UPDATED = "WarehouseUpdated";

    public static final String STOCK_ADJUSTED = "StockAdjusted";
    public static final String INVENTORY_RESERVED = "InventoryReserved";
    public static final String INVENTORY_RELEASED = "InventoryReleased";
    public static final String INVENTORY_RESERVATION_FAILED = "InventoryReservationFailed";

    public static final String ORDER_CREATED = "OrderCreated";
    public static final String ORDER_CONFIRMED = "OrderConfirmed";
    public static final String ORDER_FAILED = "OrderFailed";
    public static final String ORDER_CANCELLATION_REQUESTED = "OrderCancellationRequested";
    public static final String ORDER_CANCELLED = "OrderCancelled";
    public static final String ORDER_READY_FOR_SHIPMENT = "OrderReadyForShipment";
    public static final String ORDER_SHIPPED = "OrderShipped";
    public static final String ORDER_DELIVERED = "OrderDelivered";

    public static final String SHIPMENT_CREATED = "ShipmentCreated";
    public static final String SHIPMENT_CREATION_FAILED = "ShipmentCreationFailed";
    public static final String SHIPMENT_DISPATCHED = "ShipmentDispatched";
    public static final String SHIPMENT_DELIVERED = "ShipmentDelivered";
    public static final String SHIPMENT_CANCELLED = "ShipmentCancelled";

    private EventTypes() {
    }
}
