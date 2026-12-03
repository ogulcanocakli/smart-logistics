package com.smartlogistics.order.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.order.application.service.OrderSagaService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** shipment.events tuketicisi: saga'nin Shipment cevaplari ve sevk/teslim ilerlemesi. ShipmentCancelled yok sayilir. */
@Component
class ShipmentEventsConsumer {

    static final String CONSUMER_NAME = "order.shipment-events";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    ShipmentEventsConsumer(EventDispatcher dispatcher, OrderSagaService saga) {
        this.dispatcher = dispatcher;
        this.handlers = EventHandlers.create()
                .on(EventTypes.SHIPMENT_CREATED, EventTypes.V1, ShipmentEvents.ShipmentCreated.class,
                        saga::onShipmentCreated)
                .on(EventTypes.SHIPMENT_CREATION_FAILED, EventTypes.V1, ShipmentEvents.ShipmentCreationFailed.class,
                        saga::onShipmentCreationFailed)
                .on(EventTypes.SHIPMENT_DISPATCHED, EventTypes.V1, ShipmentEvents.ShipmentDispatched.class,
                        saga::onShipmentDispatched)
                .on(EventTypes.SHIPMENT_DELIVERED, EventTypes.V1, ShipmentEvents.ShipmentDelivered.class,
                        saga::onShipmentDelivered);
    }

    @KafkaListener(topics = Topics.SHIPMENT_EVENTS)
    void onMessage(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
