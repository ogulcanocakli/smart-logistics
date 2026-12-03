package com.smartlogistics.shipment.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

public record ShipmentItem(UUID productId, BigDecimal quantity, String unit) {
}
