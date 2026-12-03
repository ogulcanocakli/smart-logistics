package com.smartlogistics.order.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.model.Order;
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
        List<OrderEvents.OrderItem> items = o.getItems().stream()
                .map(i -> new OrderEvents.OrderItem(i.productId(), i.quantity(), i.unit())).toList();
        publish(o, EventTypes.ORDER_CREATED, new OrderEvents.OrderCreated(o.getId(), o.getOrderNumber(),
                o.getStoreId(), o.getWarehouseId(), items));
    }

    @Override
    public void orderConfirmed(Order o) {
        publish(o, EventTypes.ORDER_CONFIRMED,
                new OrderEvents.OrderConfirmed(o.getId(), o.getOrderNumber(), o.getWarehouseId()));
    }

    @Override
    public void orderFailed(Order o, String reason, String detail) {
        publish(o, EventTypes.ORDER_FAILED, new OrderEvents.OrderFailed(o.getId(), o.getOrderNumber(), reason, detail));
    }

    @Override
    public void cancellationRequested(Order o, String reason, String requestedBy) {
        publish(o, EventTypes.ORDER_CANCELLATION_REQUESTED, new OrderEvents.OrderCancellationRequested(o.getId(),
                o.getWarehouseId(), reason, requestedBy));
    }

    @Override
    public void orderCancelled(Order o) {
        publish(o, EventTypes.ORDER_CANCELLED,
                new OrderEvents.OrderCancelled(o.getId(), o.getOrderNumber(), o.getCancellationReason()));
    }
}
