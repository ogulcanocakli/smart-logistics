package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.notification.application.service.NotificationDeliveryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** PENDING bildirimleri periyodik olarak RabbitMQ'ya aktarir. Kapatma: notification.relay.enabled=false (testler). */
@Component
@ConditionalOnProperty(prefix = "notification.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
class NotificationRelay {

    private static final Logger log = LoggerFactory.getLogger(NotificationRelay.class);

    private final NotificationDeliveryService delivery;
    private final RabbitQueuePublisher publisher;

    NotificationRelay(NotificationDeliveryService delivery, RabbitQueuePublisher publisher) {
        this.delivery = delivery;
        this.publisher = publisher;
    }

    @Scheduled(fixedDelayString = "${notification.relay.interval:2s}")
    void relay() {
        try {
            int queued = delivery.relayPending(publisher);
            if (queued > 0) {
                log.debug("Queued {} notification(s)", queued);
            }
        } catch (RuntimeException e) {
            log.warn("Notification relay round failed: {}", e.toString());
        }
    }
}
