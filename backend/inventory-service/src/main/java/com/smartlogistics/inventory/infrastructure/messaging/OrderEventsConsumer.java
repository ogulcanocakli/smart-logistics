package com.smartlogistics.inventory.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.inventory.application.service.InventorySagaService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** order.events tuketicisi: saga'nin Inventory adimlari. Diger siparis event'leri (OrderConfirmed vb.) yok sayilir. */
@Component
class OrderEventsConsumer {

    static final String CONSUMER_NAME = "inventory.order-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    OrderEventsConsumer(EventDispatcher dispatcher, InventorySagaService saga) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.ORDER_CREATED, EventTypes.V1, OrderEvents.OrderCreated.class, saga::onOrderCreated)
                .on(EventTypes.ORDER_CANCELLATION_REQUESTED, EventTypes.V1, OrderEvents.OrderCancellationRequested.class,
                        saga::onOrderCancellationRequested);
    }

    @KafkaListener(topics = Topics.ORDER_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
