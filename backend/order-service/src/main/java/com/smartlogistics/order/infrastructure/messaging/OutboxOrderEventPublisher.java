package com.smartlogistics.order.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.Store;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class OutboxOrderEventPublisher implements OrderEventPublisher {

    private static final String AGGREGATE_TYPE = "Order";

    private final OutboxEventPublisher outbox;

    OutboxOrderEventPublisher(OutboxEventPublisher outbox) {
        this.outbox = outbox;
    }

    private void publish(Order order, String type, Object payload) {
        // Partition key = orderId: bir siparisin tum event'leri sirali islenir (iptal, rezervasyonu "gecemez").
        outbox.publish(Topics.ORDER_EVENTS, AGGREGATE_TYPE, order.getId().toString(), type, EventTypes.V1, payload);
    }

    @Override
    public void orderCreated(Order o) {
        publish(o, EventTypes.ORDER_CREATED, new OrderEvents.OrderCreated(o.getId(), o.getOrderNumber(),
                o.getStoreId(), o.getWarehouseId(), items(o)));
    }

    @Override
    public void orderConfirmed(Order o, Store store) {
        publish(o, EventTypes.ORDER_CONFIRMED, new OrderEvents.OrderConfirmed(o.getId(), o.getOrderNumber(),
                o.getWarehouseId(), o.getStoreId(), store.code(), store.name(), store.city(), items(o)));
    }

    @Override
    public void orderFailed(Order o, String reason, String detail) {
        publish(o, EventTypes.ORDER_FAILED, new OrderEvents.OrderFailed(o.getId(), o.getOrderNumber(), reason, detail, o.getStoreId()));
    }

    @Override
    public void cancellationRequested(Order o, String reason, String requestedBy) {
        publish(o, EventTypes.ORDER_CANCELLATION_REQUESTED, new OrderEvents.OrderCancellationRequested(o.getId(),
                o.getWarehouseId(), reason, requestedBy));
    }

    @Override
    public void orderCancelled(Order o) {
        publish(o, EventTypes.ORDER_CANCELLED,
                new OrderEvents.OrderCancelled(o.getId(), o.getOrderNumber(), o.getCancellationReason(),
                        o.getStoreId()));
    }

    @Override
    public void readyForShipment(Order o) {
        publish(o, EventTypes.ORDER_READY_FOR_SHIPMENT,
                new OrderEvents.OrderReadyForShipment(o.getId(), o.getOrderNumber(), o.getShipmentId()));
    }

    @Override
    public void orderShipped(Order o) {
        publish(o, EventTypes.ORDER_SHIPPED,
                new OrderEvents.OrderShipped(o.getId(), o.getOrderNumber(), o.getShipmentId(), o.getStoreId()));
    }

    @Override
    public void orderDelivered(Order o) {
        publish(o, EventTypes.ORDER_DELIVERED,
                new OrderEvents.OrderDelivered(o.getId(), o.getOrderNumber(), o.getShipmentId(), o.getStoreId()));
    }

    private static List<OrderEvents.OrderItem> items(Order o) {
        return o.getItems().stream()
                .map(i -> new OrderEvents.OrderItem(i.productId(), i.quantity(), i.unit())).toList();
    }
}
