package com.smartlogistics.product.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.product.application.port.ProductEventPublisher;
import com.smartlogistics.product.domain.model.Product;
import org.springframework.stereotype.Component;

@Component
class OutboxProductEventPublisher implements ProductEventPublisher {

    private static final String AGGREGATE_TYPE = "Product";

    private final OutboxEventPublisher outbox;

    OutboxProductEventPublisher(OutboxEventPublisher outbox) {
        this.outbox = outbox;
    }

    @Override
    public void productCreated(Product p) {
        outbox.publish(Topics.PRODUCT_EVENTS, AGGREGATE_TYPE, p.getId().toString(), EventTypes.PRODUCT_CREATED,
                EventTypes.V1, new ProductEvents.ProductCreated(p.getId(), p.getSku(), p.getBarcode(), p.getName(),
                        p.getCategoryId(), p.getUnit().name(), p.isActive()));
    }

    @Override
    public void productUpdated(Product p) {
        outbox.publish(Topics.PRODUCT_EVENTS, AGGREGATE_TYPE, p.getId().toString(), EventTypes.PRODUCT_UPDATED,
                EventTypes.V1, new ProductEvents.ProductUpdated(p.getId(), p.getSku(), p.getBarcode(), p.getName(),
                        p.getCategoryId(), p.getUnit().name(), p.isActive()));
    }

    @Override
    public void productDeactivated(Product p) {
        outbox.publish(Topics.PRODUCT_EVENTS, AGGREGATE_TYPE, p.getId().toString(), EventTypes.PRODUCT_DEACTIVATED,
                EventTypes.V1, new ProductEvents.ProductDeactivated(p.getId(), p.getSku()));
    }
}
