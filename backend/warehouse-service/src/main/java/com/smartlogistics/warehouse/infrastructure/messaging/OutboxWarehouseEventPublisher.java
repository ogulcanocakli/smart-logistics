package com.smartlogistics.warehouse.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.Topics;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.warehouse.application.port.WarehouseEventPublisher;
import com.smartlogistics.warehouse.domain.model.Warehouse;
import org.springframework.stereotype.Component;

@Component
class OutboxWarehouseEventPublisher implements WarehouseEventPublisher {

    private static final String AGGREGATE_TYPE = "Warehouse";

    private final OutboxEventPublisher outbox;

    OutboxWarehouseEventPublisher(OutboxEventPublisher outbox) {
        this.outbox = outbox;
    }

    @Override
    public void warehouseCreated(Warehouse w) {
        outbox.publish(Topics.WAREHOUSE_EVENTS, AGGREGATE_TYPE, w.getId().toString(), EventTypes.WAREHOUSE_CREATED,
                EventTypes.V1, new WarehouseEvents.WarehouseCreated(w.getId(), w.getCode(), w.getName(), w.getCity(),
                        w.getCountry(), w.getStatus().name()));
    }

    @Override
    public void warehouseUpdated(Warehouse w) {
        outbox.publish(Topics.WAREHOUSE_EVENTS, AGGREGATE_TYPE, w.getId().toString(), EventTypes.WAREHOUSE_UPDATED,
                EventTypes.V1, new WarehouseEvents.WarehouseUpdated(w.getId(), w.getCode(), w.getName(), w.getCity(),
                        w.getCountry(), w.getStatus().name()));
    }
}
