package com.smartlogistics.notification.application.service;

import com.smartlogistics.notification.application.port.EmailSender;
import com.smartlogistics.notification.application.port.EmailSender.EmailDeliveryException;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Teslimat mantigi (RabbitMQ'dan bagimsiz, test edilebilir):
 * <ul>
 *   <li>{@link #relayPending}: PENDING gorevleri {@link QueuePublisher} ile kuyruga alir (yayin onayi sonrasi QUEUED);</li>
 *   <li>{@link #deliver}: idempotent teslimat. Yalnizca QUEUED gorev islenir; ayni mesaj ikinci kez gelirse
 *       (cift yayin, yeniden teslim) hicbir sey yapmaz.</li>
 * </ul>
 * Garanti: at-least-once. Gonderim ile SENT isaretlemesi arasinda cokus olursa ayni e-posta ikinci kez gonderilebilir;
 * gercek adaptor saglayiciya {@code notificationId}'yi idempotency anahtari olarak vermelidir.
 */
@Service
public class NotificationDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryService.class);

    /** Kuyruga yayin soyutlamasi: yayin onayi gelmeden donmez, basarisizsa istisna firlatir. */
    public interface QueuePublisher {
        void publish(UUID notificationId);
    }

    /** Teslimat sonucu (test ve loglama icin). */
    public enum Outcome {
        SENT, SKIPPED
    }

    private final NotificationRepository notifications;
    private final EmailSender emailSender;
    private final NotificationProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public NotificationDeliveryService(NotificationRepository notifications, EmailSender emailSender,
                                       NotificationProperties properties, PlatformTransactionManager txManager,
                                       Clock clock) {
        this.notifications = notifications;
        this.emailSender = emailSender;
        this.properties = properties;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /**
     * Bir tur: kayip (cok uzun QUEUED) gorevleri PENDING'e dondurur, PENDING gorevleri kilitleyip QUEUED olarak
     * COMMIT eder, ardindan commit'ten SONRA kuyruga yayinlar.
     *
     * <p>Sira onemlidir: mesaj commit'ten once yayinlanirsa worker mesaji hemen alip satiri henuz PENDING gorur,
     * isleyecek bir sey bulamadan mesaji ack eder ve gorev QUEUED'ta takili kalir. Commit-sonra-yayin sirasinda
     * yayin basarisiz olursa (veya surec arada cokerse) kuyrukta mesaj olmayan QUEUED satirlari kalir: yayin hatasinda
     * geri PENDING yapilir, cokusta {@code requeue-after} kurtarmasi yeniden kuyruga alir. Mesaj kopyalanabilir
     * (at-least-once); worker idempotenttir.
     *
     * @return bu turda kuyruga yayinlanan gorev sayisi
     */
    public int relayPending(QueuePublisher publisher) {
        List<UUID> claimed = tx.execute(status -> {
            Instant now = Instant.now(clock);
            int recovered = notifications.requeueStale(now.minus(properties.relay().requeueAfter()), now);
            if (recovered > 0) {
                log.warn("Re-queued {} notification(s) stuck in QUEUED for over {}", recovered,
                        properties.relay().requeueAfter());
            }
            List<UUID> ids = new java.util.ArrayList<>();
            for (Notification n : notifications.lockPending(properties.relay().batchSize())) {
                if (notifications.markQueued(n.id(), now)) {
                    ids.add(n.id());
                }
            }
            return ids;
        });
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        int published = 0;
        for (int i = 0; i < claimed.size(); i++) {
            UUID id = claimed.get(i);
            try {
                publisher.publish(id);
                published++;
            } catch (RuntimeException e) {
                log.warn("Queue publish failed for notification {}; reverting the rest of the round to PENDING: {}",
                        id, e.toString());
                Instant now = Instant.now(clock);
                for (UUID unpublished : claimed.subList(i, claimed.size())) {
                    notifications.markPending(unpublished, now);
                }
                break;
            }
        }
        return published;
    }

    /**
     * Tek mesajin teslimati (blokleyici yeniden deneme dahil). Basarisiz olursa denemeler tukenince gorev FAILED
     * olur ve {@link DeliveryFailedException} firlatilir (mesaj DLQ'ya gitmeli).
     */
    public Outcome deliver(UUID notificationId) {
        int attempts = properties.worker().maxAttempts();
        long backoff = properties.worker().initialBackoff().toMillis();
        String lastError = "unknown";
        for (int attempt = 1; attempt <= attempts; attempt++) {
            Optional<Notification> current = notifications.beginAttempt(notificationId, Instant.now(clock));
            if (current.isEmpty()) {
                log.info("Notification {} is not QUEUED (already processed or unknown); skipping", notificationId);
                return Outcome.SKIPPED;
            }
            Notification n = current.get();
            try {
                emailSender.send(new EmailSender.EmailMessage(n.id(), n.recipient(), n.subject(), n.body()));
                notifications.markSent(n.id(), Instant.now(clock));
                log.info("Notification {} sent on attempt {}", n.id(), n.attempts());
                return Outcome.SENT;
            } catch (EmailDeliveryException e) {
                lastError = abbreviate(e.getMessage());
                log.warn("Notification {} attempt {}/{} failed: {}", n.id(), attempt, attempts, lastError);
                if (attempt < attempts) {
                    sleep(backoff);
                    backoff = Math.min((long) (backoff * properties.worker().multiplier()),
                            properties.worker().maxBackoff().toMillis());
                }
            }
        }
        notifications.markFailed(notificationId, lastError, Instant.now(clock));
        log.error("Notification {} failed after {} attempts; dead-lettering", notificationId, attempts);
        throw new DeliveryFailedException(notificationId, lastError);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry", e);
        }
    }

    private static String abbreviate(String message) {
        String text = message == null ? "delivery failed" : NotificationTemplates.clean(message, 300);
        return text.isEmpty() ? "delivery failed" : text;
    }

    public static class DeliveryFailedException extends RuntimeException {

        public DeliveryFailedException(UUID id, String reason) {
            super("Notification " + id + " could not be delivered: " + reason);
        }
    }
}
