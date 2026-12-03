package com.smartlogistics.order.application.service;

import com.smartlogistics.order.domain.model.Order;

/** replayed=true: ayni Idempotency-Key ile daha once olusturulmus siparis donuldu. */
public record CreateOrderResult(Order order, boolean replayed) {
}
