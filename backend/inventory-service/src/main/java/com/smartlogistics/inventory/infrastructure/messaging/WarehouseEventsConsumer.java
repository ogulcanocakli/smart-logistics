package com.smartlogistics.inventory.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.Topics;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.inventory.application.service.ReferenceDataService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class WarehouseEventsConsumer {

    static final String CONSUMER_NAME = "inventory.warehouse-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    WarehouseEventsConsumer(EventDispatcher dispatcher, ReferenceDataService refs) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.WAREHOUSE_CREATED, EventTypes.V1, WarehouseEvents.WarehouseCreated.class,
                        refs::onWarehouseCreated)
                .on(EventTypes.WAREHOUSE_UPDATED, EventTypes.V1, WarehouseEvents.WarehouseUpdated.class,
                        refs::onWarehouseUpdated);
    }

    @KafkaListener(topics = Topics.WAREHOUSE_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
