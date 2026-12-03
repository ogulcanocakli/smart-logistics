package com.smartlogistics.order.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderItem(UUID productId, BigDecimal quantity, String unit) {
}
