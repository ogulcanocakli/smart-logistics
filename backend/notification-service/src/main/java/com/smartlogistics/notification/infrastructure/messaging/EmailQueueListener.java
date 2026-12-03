package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.notification.application.service.NotificationDeliveryService;
import com.smartlogistics.notification.application.service.NotificationDeliveryService.DeliveryFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * E-posta kuyrugu worker'i. Gecici hatalar {@link NotificationDeliveryService#deliver} icinde bloklayici ustel
 * backoff ile yeniden denenir; tukenince gorev FAILED olur ve mesaj reddedilir (requeue yok) => DLX uzerinden DLQ.
 */
@Component
@ConditionalOnProperty(prefix = "notification.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
class EmailQueueListener {

    private static final Logger log = LoggerFactory.getLogger(EmailQueueListener.class);

    private final NotificationDeliveryService delivery;

    EmailQueueListener(NotificationDeliveryService delivery) {
        this.delivery = delivery;
    }

    @RabbitListener(queues = RabbitTopology.EMAIL_QUEUE)
    void onMessage(String body) {
        UUID id;
        try {
            id = UUID.fromString(body.trim());
        } catch (IllegalArgumentException e) {
            // Zehirli mesaj: tekrar denemenin anlami yok, dogrudan DLQ.
            log.error("Dead-lettering a malformed notification message");
            throw new AmqpRejectAndDontRequeueException("Malformed notification id", e);
        }
        try {
            delivery.deliver(id);
        } catch (DeliveryFailedException e) {
            throw new AmqpRejectAndDontRequeueException(e.getMessage(), e);
        }
    }
}
