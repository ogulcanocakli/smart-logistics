package com.smartlogistics.order.domain.model;

/**
 * Saga'nin hangi adimda oldugu: STOCK_RESERVATION (Inventory cevabi bekleniyor) -> SHIPMENT_CREATION (sevkiyatin
 * planlanmasi bekleniyor) -> FULFILLMENT (hazirlik, sevk, teslim) ; COMPENSATION (stok serbest birakma bekleniyor).
 */
public enum SagaStep {
    STOCK_RESERVATION, SHIPMENT_CREATION, FULFILLMENT, COMPENSATION
}
