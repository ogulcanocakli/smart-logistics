package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.notification.application.service.EventNotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** order.events tuketicisi: siparis yasam dongusu event'lerini bildirim gorevlerine cevirir; digerleri yok sayilir. */
@Component
class OrderEventsConsumer {

    static final String CONSUMER_NAME = "notification.order-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    OrderEventsConsumer(EventDispatcher dispatcher, EventNotificationService notifications) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.ORDER_CREATED, EventTypes.V1, OrderEvents.OrderCreated.class,
                        notifications::onOrderCreated)
                .on(EventTypes.ORDER_FAILED, EventTypes.V1, OrderEvents.OrderFailed.class,
                        notifications::onOrderFailed)
                .on(EventTypes.ORDER_CANCELLED, EventTypes.V1, OrderEvents.OrderCancelled.class,
                        notifications::onOrderCancelled)
                .on(EventTypes.ORDER_SHIPPED, EventTypes.V1, OrderEvents.OrderShipped.class,
                        notifications::onOrderShipped)
                .on(EventTypes.ORDER_DELIVERED, EventTypes.V1, OrderEvents.OrderDelivered.class,
                        notifications::onOrderDelivered);
    }

    @KafkaListener(topics = Topics.ORDER_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
