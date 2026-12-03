package com.smartlogistics.notification.domain.model;

import java.time.Instant;
import java.util.UUID;

/** Bir bildirim gorevi (degismez goruntu). Durum gecisleri veritabaninda kosullu UPDATE ile yapilir (yaris yok). */
public record Notification(UUID id, String dedupeKey, String eventType, UUID sourceEventId, String correlationId,
                           Channel channel, String recipient, String subject, String body, NotificationStatus status,
                           int attempts, String lastError, UUID orderId, UUID storeId, Instant createdAt,
                           Instant queuedAt, Instant sentAt, Instant readAt, Instant updatedAt) {

    public static final String MANUAL = "MANUAL";

    /** E-posta gorevi: kuyruga alinmayi bekler. */
    public static Notification email(String dedupeKey, String eventType, UUID sourceEventId, String correlationId,
                                     String recipient, String subject, String body, UUID orderId, UUID storeId,
                                     Instant now) {
        return new Notification(UUID.randomUUID(), dedupeKey, eventType, sourceEventId, correlationId, Channel.EMAIL,
                recipient, subject, body, NotificationStatus.PENDING, 0, null, orderId, storeId, now, null, null, null,
                now);
    }

    /** Uygulama ici bildirim: olustugu anda gonderilmis (gorunur) sayilir. */
    public static Notification inApp(String dedupeKey, String eventType, UUID sourceEventId, String correlationId,
                                     String userId, String subject, String body, UUID orderId, UUID storeId,
                                     Instant now) {
        return new Notification(UUID.randomUUID(), dedupeKey, eventType, sourceEventId, correlationId, Channel.IN_APP,
                userId, subject, body, NotificationStatus.SENT, 0, null, orderId, storeId, now, null, now, null, now);
    }
}
