package com.smartlogistics.notification.domain.repository;

import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.NotificationStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository {

    /** @return false: ayni dedupe_key zaten var (ayni event+abonelik tekrar islendi), satir eklenmedi. */
    boolean insert(Notification notification);

    Optional<Notification> findById(UUID id);

    PageResult<Notification> search(NotificationStatus status, String eventType, PageQuery pageQuery);

    PageResult<Notification> inbox(String userId, boolean unreadOnly, PageQuery pageQuery);

    /** Acik transaction icinde, baska relay ornekleriyle cakismadan (SKIP LOCKED) PENDING e-posta gorevlerini kilitler. */
    List<Notification> lockPending(int limit);

    /** PENDING -> QUEUED (RabbitMQ yayin onayindan sonra). */
    boolean markQueued(UUID id, Instant now);

    /** QUEUED -> PENDING: yayin basarisiz oldu (kuyrukta mesaj yok), gorev sonraki turda yeniden denenir. */
    boolean markPending(UUID id, Instant now);

    /**
     * Kuyruga alinmis (QUEUED) ama {@code before}'dan eski gorevleri PENDING'e dondurur (mesaj kaybi/broker temizligi
     * kurtarma yolu). Worker idempotent oldugu icin olasi cift mesaj zarar vermez.
     */
    int requeueStale(Instant before, Instant now);

    /** QUEUED ise deneme sayisini artirip satiri dondurur; QUEUED degilse (zaten islendi/iptal) bos. */
    Optional<Notification> beginAttempt(UUID id, Instant now);

    /** QUEUED -> SENT. */
    boolean markSent(UUID id, Instant now);

    /** QUEUED -> FAILED (denemeler tukendi). */
    boolean markFailed(UUID id, String error, Instant now);

    /** Yalnizca denemeler tukenip FAILED olmus gorevi PENDING'e dondurur; baska durumda false. */
    boolean requeueFailed(UUID id, Instant now);

    /** Yalnizca sahibinin IN_APP bildirimini okundu isaretler. @return false: bulunamadi/sahibi degil */
    boolean markRead(UUID id, String userId, Instant now);
}
