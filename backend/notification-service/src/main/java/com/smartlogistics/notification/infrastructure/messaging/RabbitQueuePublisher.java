package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.notification.application.service.NotificationDeliveryService.QueuePublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Bildirim kimligini kuyruga YAYIN ONAYIYLA (publisher confirm) yazar. Mesaj govdesi yalnizca bildirim kimligidir:
 * alici/icerik broker'a gitmez, worker veritabanindan okur. Onay gelmez veya broker reddederse istisna firlatir
 * (satir QUEUED olmaz). Yonlendirilemeyen mesaj (mandatory) loglanir; kayip mesaj requeue-after ile kurtarilir.
 */
@Component
class RabbitQueuePublisher implements QueuePublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitQueuePublisher.class);
    private static final long CONFIRM_TIMEOUT_MS = 5_000;

    private final RabbitTemplate rabbit;

    RabbitQueuePublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
        this.rabbit.setReturnsCallback(returned -> log.error("Notification message was returned as unroutable: "
                + "exchange={} routingKey={} replyText={}", returned.getExchange(), returned.getRoutingKey(),
                returned.getReplyText()));
    }

    @Override
    public void publish(UUID notificationId) {
        Message message = new Message(notificationId.toString().getBytes(StandardCharsets.UTF_8), properties());
        rabbit.invoke(operations -> {
            operations.send(RabbitTopology.EXCHANGE, RabbitTopology.ROUTING_KEY, message);
            operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);
            return null;
        });
    }

    private static MessageProperties properties() {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        return properties;
    }
}
