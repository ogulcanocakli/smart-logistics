package com.smartlogistics.notification.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ topolojisi (uygulama acilisinda RabbitAdmin ile bildirilir; idempotent):
 * <pre>
 *   notifications.exchange --[notification.email]--> notifications.email  --(reddedilir/tukenir)--> notifications.dlx
 *   notifications.dlx      --[notification.email.dead]--> notifications.email.dlq
 * </pre>
 * Kuyruklar dayanikli (durable); mesajlar kalicidir.
 */
@Configuration
public class RabbitTopology {

    public static final String EXCHANGE = "notifications.exchange";
    public static final String ROUTING_KEY = "notification.email";
    public static final String EMAIL_QUEUE = "notifications.email";

    public static final String DEAD_LETTER_EXCHANGE = "notifications.dlx";
    public static final String DEAD_LETTER_ROUTING_KEY = "notification.email.dead";
    public static final String DEAD_LETTER_QUEUE = "notifications.email.dlq";

    @Bean
    DirectExchange notificationsExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    DirectExchange notificationsDeadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    Queue emailQueue() {
        return QueueBuilder.durable(EMAIL_QUEUE).deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DEAD_LETTER_ROUTING_KEY).build();
    }

    @Bean
    Queue emailDeadLetterQueue() {
        return QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding emailBinding(Queue emailQueue, DirectExchange notificationsExchange) {
        return BindingBuilder.bind(emailQueue).to(notificationsExchange).with(ROUTING_KEY);
    }

    @Bean
    Binding emailDeadLetterBinding(Queue emailDeadLetterQueue, DirectExchange notificationsDeadLetterExchange) {
        return BindingBuilder.bind(emailDeadLetterQueue).to(notificationsDeadLetterExchange)
                .with(DEAD_LETTER_ROUTING_KEY);
    }
}
