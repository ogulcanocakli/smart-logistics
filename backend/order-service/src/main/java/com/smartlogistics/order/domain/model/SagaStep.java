package com.smartlogistics.order.domain.model;

/** Saga'nin hangi adimda oldugu. FULFILLMENT, Milestone 5'te sevkiyat adimlariyla genisler. */
public enum SagaStep {
    STOCK_RESERVATION, FULFILLMENT, COMPENSATION
}
