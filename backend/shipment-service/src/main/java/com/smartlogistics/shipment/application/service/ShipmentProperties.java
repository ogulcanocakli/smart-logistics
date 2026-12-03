package com.smartlogistics.shipment.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

/** Sevkiyat ayarlari (shipment.*). */
@ConfigurationProperties(prefix = "shipment")
public record ShipmentProperties(@DefaultValue("10000") BigDecimal maxTotalQuantity) {
}
