package com.smartlogistics.shipment.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.shipment.application.service.ShipmentSagaService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** order.events tuketicisi: saga'nin Shipment adimlari. Diger siparis event'leri yok sayilir. */
@Component
class OrderEventsConsumer {

    static final String CONSUMER_NAME = "shipment.order-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    OrderEventsConsumer(EventDispatcher dispatcher, ShipmentSagaService saga) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.ORDER_CONFIRMED, EventTypes.V1, OrderEvents.OrderConfirmed.class,
                        saga::onOrderConfirmed)
                .on(EventTypes.ORDER_READY_FOR_SHIPMENT, EventTypes.V1, OrderEvents.OrderReadyForShipment.class,
                        saga::onOrderReadyForShipment)
                .on(EventTypes.ORDER_CANCELLATION_REQUESTED, EventTypes.V1, OrderEvents.OrderCancellationRequested.class,
                        saga::onOrderCancellationRequested);
    }

    @KafkaListener(topics = Topics.ORDER_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
