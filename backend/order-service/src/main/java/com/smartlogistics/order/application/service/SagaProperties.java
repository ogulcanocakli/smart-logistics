package com.smartlogistics.order.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Saga zaman asimi ayarlari (order.saga.*). */
@ConfigurationProperties(prefix = "order.saga")
public record SagaProperties(
        @DefaultValue("2m") Duration reservationTimeout,
        /** Sevkiyatin planlanmasi (ShipmentCreated/ShipmentCreationFailed) bu sure icinde gelmezse telafi baslar. */
        @DefaultValue("2m") Duration shipmentTimeout,
        @DefaultValue("5m") Duration cancellationTimeout,
        @DefaultValue("15s") Duration timeoutCheckInterval) {
}
