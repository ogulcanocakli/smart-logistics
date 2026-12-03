package com.smartlogistics.notification.domain.model;

import java.time.Instant;
import java.util.UUID;

/** Abonelik: {@code eventType} gerceklestiginde {@code target}'a {@code channel} uzerinden bildirim gider. */
public record Subscription(UUID id, Channel channel, String target, String eventType, UUID storeId,
                           String createdBy, Instant createdAt) {
}
