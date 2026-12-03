package com.smartlogistics.notification.domain.model;

/**
 * PENDING (olustu, kuyruga alinmadi) -> QUEUED (RabbitMQ onayladi) -> SENT | FAILED. FAILED -> PENDING (elle yeniden deneme).
 * IN_APP bildirimler dogrudan SENT olarak olusur.
 */
public enum NotificationStatus {
    PENDING, QUEUED, SENT, FAILED
}
