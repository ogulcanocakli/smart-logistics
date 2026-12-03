package com.smartlogistics.notification.application.service;

import com.smartlogistics.notification.domain.exception.DuplicateSubscriptionException;
import com.smartlogistics.notification.domain.exception.NotificationNotFoundException;
import com.smartlogistics.notification.domain.exception.NotificationNotRetryableException;
import com.smartlogistics.notification.domain.exception.SubscriptionNotFoundException;
import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.NotificationStatus;
import com.smartlogistics.notification.domain.model.Subscription;
import com.smartlogistics.notification.domain.repository.NotificationRepository;
import com.smartlogistics.notification.domain.repository.PageQuery;
import com.smartlogistics.notification.domain.repository.PageResult;
import com.smartlogistics.notification.domain.repository.SubscriptionRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** API is mantigi: gorev sorgulama/yeniden deneme/elle kuyruga alma, abonelikler, gelen kutusu. */
@Service
public class NotificationService {

    static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,255}\\.[A-Za-z]{2,}$");
    static final int MAX_EMAIL_LENGTH = 320;

    private final NotificationRepository notifications;
    private final SubscriptionRepository subscriptions;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, SubscriptionRepository subscriptions,
                               Clock clock) {
        this.notifications = notifications;
        this.subscriptions = subscriptions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Notification> search(NotificationStatus status, String eventType, PageQuery pageQuery) {
        return notifications.search(status, eventType, pageQuery);
    }

    @Transactional(readOnly = true)
    public Notification get(UUID id) {
        return notifications.findById(id).orElseThrow(() -> new NotificationNotFoundException(id));
    }

    /** Elle e-posta gorevi: PENDING olusur, relay kuyruga alir. Icerik temizlenir (baslik enjeksiyonu onlemi). */
    @Transactional
    public Notification enqueueManual(String recipient, String subject, String body) {
        String to = validEmail(recipient);
        String cleanSubject = NotificationTemplates.clean(subject, 150);
        String cleanBody = body == null ? "" : body.replaceAll("[\\p{Cc}&&[^\\n\\t]]", " ").trim();
        if (cleanSubject.isEmpty() || cleanBody.isEmpty()) {
            throw new IllegalArgumentException("subject and body must not be blank");
        }
        if (cleanBody.length() > 1900) {
            throw new IllegalArgumentException("body must be at most 1900 characters");
        }
        Notification n = Notification.email(null, Notification.MANUAL, null, null, to, cleanSubject, cleanBody, null,
                null, Instant.now(clock));
        notifications.insert(n);
        return n;
    }

    /** FAILED gorevi yeniden PENDING yapar (deneme sayaci sifirlanir); baska durumdaysa 409. */
    @Transactional
    public Notification retry(UUID id) {
        Notification n = get(id);
        if (!notifications.requeueFailed(id, Instant.now(clock))) {
            throw new NotificationNotRetryableException(id, n.status());
        }
        return get(id);
    }

    // ------------------------------------------------------------------ abonelikler

    @Transactional
    public Subscription subscribe(Channel channel, String target, String eventType, UUID storeId, String createdBy) {
        if (!NotificationTemplates.supports(eventType)) {
            throw new IllegalArgumentException("Unsupported eventType '" + eventType + "'. Supported: "
                    + NotificationTemplates.supportedEventTypes());
        }
        String normalized = channel == Channel.EMAIL ? validEmail(target).toLowerCase(java.util.Locale.ROOT)
                : validUserId(target);
        Subscription s = new Subscription(UUID.randomUUID(), channel, normalized, eventType, storeId, createdBy,
                Instant.now(clock));
        try {
            subscriptions.insert(s);
        } catch (DuplicateKeyException e) {
            throw new DuplicateSubscriptionException();
        }
        return s;
    }

    @Transactional(readOnly = true)
    public List<Subscription> subscriptions() {
        return subscriptions.findAll();
    }

    @Transactional
    public void unsubscribe(UUID id) {
        if (!subscriptions.delete(id)) {
            throw new SubscriptionNotFoundException(id);
        }
    }

    // ------------------------------------------------------------------ gelen kutusu

    @Transactional(readOnly = true)
    public PageResult<Notification> inbox(String userId, boolean unreadOnly, PageQuery pageQuery) {
        return notifications.inbox(userId, unreadOnly, pageQuery);
    }

    /** Yalnizca kendi bildirimi okundu isaretlenir; baskasininki "yok" gibi davranir (404). */
    @Transactional
    public void markRead(UUID id, String userId) {
        if (!notifications.markRead(id, userId, Instant.now(clock))) {
            throw new NotificationNotFoundException(id);
        }
    }

    // ------------------------------------------------------------------ dogrulama

    private static String validEmail(String value) {
        String email = value == null ? "" : value.trim();
        if (email.length() > MAX_EMAIL_LENGTH || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("A valid email address is required");
        }
        return email;
    }

    private static String validUserId(String value) {
        try {
            return UUID.fromString(value == null ? "" : value.trim()).toString();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("target must be a user id (UUID) for IN_APP subscriptions");
        }
    }
}
