package com.smartlogistics.order.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.order.application.service.OrderSagaService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** inventory.events tuketicisi: saga'nin Inventory cevaplari. Diger event turleri (StockAdjusted vb.) yok sayilir. */
@Component
class InventoryEventsConsumer {

    static final String CONSUMER_NAME = "order.inventory-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    InventoryEventsConsumer(EventDispatcher dispatcher, OrderSagaService saga) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.INVENTORY_RESERVED, EventTypes.V1, InventoryEvents.InventoryReserved.class,
                        saga::onInventoryReserved)
                .on(EventTypes.INVENTORY_RESERVATION_FAILED, EventTypes.V1,
                        InventoryEvents.InventoryReservationFailed.class, saga::onReservationFailed)
                .on(EventTypes.INVENTORY_RELEASED, EventTypes.V1, InventoryEvents.InventoryReleased.class,
                        saga::onInventoryReleased);
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
