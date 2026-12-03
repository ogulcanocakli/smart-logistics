package com.smartlogistics.inventory.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.inventory.application.service.ReferenceDataService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * product.events tuketicisi. Hatalar yutulmaz: gecici hata -> retry + backoff, kalici hata veya denemeler
 * tukenirse mesaj product.events.DLT'ye gider (bkz. docs/runbooks/dead-letter-queue.md).
 */
@Component
class ProductEventsConsumer {

    static final String CONSUMER_NAME = "inventory.product-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    ProductEventsConsumer(EventDispatcher dispatcher, ReferenceDataService refs) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.PRODUCT_CREATED, EventTypes.V1, ProductEvents.ProductCreated.class,
                        refs::onProductCreated)
                .on(EventTypes.PRODUCT_UPDATED, EventTypes.V1, ProductEvents.ProductUpdated.class,
                        refs::onProductUpdated)
                .on(EventTypes.PRODUCT_DEACTIVATED, EventTypes.V1, ProductEvents.ProductDeactivated.class,
                        refs::onProductDeactivated);
    }

    @KafkaListener(topics = Topics.PRODUCT_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
