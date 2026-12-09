package com.smartlogistics.shipment.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.shipment.application.port.ShipmentEventPublisher;
import com.smartlogistics.shipment.domain.model.Shipment;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class OutboxShipmentEventPublisher implements ShipmentEventPublisher {

    private static final String AGGREGATE_TYPE = "Shipment";

    private final OutboxEventPublisher outbox;

    OutboxShipmentEventPublisher(OutboxEventPublisher outbox) {
        this.outbox = outbox;
    }

    private void publish(String key, String type, Object payload) {
        outbox.publish(Topics.SHIPMENT_EVENTS, AGGREGATE_TYPE, key, type, EventTypes.V1, payload);
    }

    @Override
    public void shipmentCreated(Shipment s) {
        publish(s.getId().toString(), EventTypes.SHIPMENT_CREATED,
                new ShipmentEvents.ShipmentCreated(s.getId(), s.getShipmentNumber(), s.getOrderId(), s.getWarehouseId(),
                        s.getOrderNumber(), s.getStoreId()));
    }

    @Override
    public void shipmentCreationFailed(UUID orderId, String reason, String detail) {
        // Sevkiyat olusmadigi icin partition key = orderId.
        publish(orderId.toString(), EventTypes.SHIPMENT_CREATION_FAILED,
                new ShipmentEvents.ShipmentCreationFailed(orderId, reason, detail));
    }

    @Override
    public void shipmentDispatched(Shipment s) {
        publish(s.getId().toString(), EventTypes.SHIPMENT_DISPATCHED, new ShipmentEvents.ShipmentDispatched(s.getId(),
                s.getOrderId(), s.getCarrier(), s.getVehiclePlate(), s.getPackageCount(), s.getDispatchedAt()));
    }

    @Override
    public void shipmentDelivered(Shipment s) {
        publish(s.getId().toString(), EventTypes.SHIPMENT_DELIVERED,
                new ShipmentEvents.ShipmentDelivered(s.getId(), s.getOrderId(), s.getReceivedBy(), s.getDeliveredAt()));
    }

    @Override
    public void shipmentCancelled(Shipment s, String reason) {
        publish(s.getId().toString(), EventTypes.SHIPMENT_CANCELLED,
                new ShipmentEvents.ShipmentCancelled(s.getId(), s.getOrderId(), reason));
    }
}
