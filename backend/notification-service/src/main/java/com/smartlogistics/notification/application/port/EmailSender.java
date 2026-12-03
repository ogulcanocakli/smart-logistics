package com.smartlogistics.notification.application.port;

/**
 * E-posta gonderim portu. Gercek bir saglayici (SMTP, SES vb.) yalnizca bu arayuzu uygular; simdilik mock adaptor
 * vardir. Gercek adaptor, kopya gonderimi onlemek icin {@link EmailMessage#notificationId()}'yi saglayicinin
 * idempotency anahtari olarak kullanmalidir (worker at-least-once calisir).
 */
public interface EmailSender {

    /** @throws EmailDeliveryException gonderim basarisiz (gecici veya kalici); worker yeniden dener, sonunda FAILED yapar */
    void send(EmailMessage message);

    record EmailMessage(java.util.UUID notificationId, String to, String subject, String body) {
    }

    class EmailDeliveryException extends RuntimeException {

        public EmailDeliveryException(String message) {
            super(message);
        }

        public EmailDeliveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
