package com.smartlogistics.order.domain.model;

import java.time.Instant;

/** Durum gecis kaydi: kim, ne zaman, hangi durumdan hangisine, neden. from ilk kayitta null'dir. */
public record StatusChange(OrderStatus from, OrderStatus to, String actor, String reason, Instant occurredAt) {
}
