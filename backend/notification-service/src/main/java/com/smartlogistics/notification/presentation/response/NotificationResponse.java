package com.smartlogistics.notification.presentation.response;

import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(UUID id, String eventType, Channel channel, String recipient, String subject,
                                   String body, NotificationStatus status, int attempts, String lastError,
                                   UUID orderId, UUID storeId, Instant createdAt, Instant queuedAt, Instant sentAt,
                                   Instant readAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.id(), n.eventType(), n.channel(), n.recipient(), n.subject(), n.body(),
                n.status(), n.attempts(), n.lastError(), n.orderId(), n.storeId(), n.createdAt(), n.queuedAt(),
                n.sentAt(), n.readAt());
    }
}
