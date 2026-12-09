package com.smartlogistics.search.infrastructure.messaging;

import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.search.application.projection.ProjectionHandlers;
import com.smartlogistics.search.application.projection.ProjectionWriter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Canli projection tuketicileri: urun, siparis ve sevkiyat olaylarini alias'lar uzerinden indekslere yazar. Handler'lar
 * dogal olarak idempotenttir (zaman/derece korumali scripted upsert), bu yuzden inbox gerekmez. Gecici hata (ornegin
 * Elasticsearch erisilemez) ustel backoff ile yeniden denenir, tukenirse mesaj {@code <topic>.DLT}'ye gider; indeks
 * ana veri kaynagi olmadigi icin kayip bir olay yeniden olusturma ile giderilir (ADR-015).
 */
@Component
class ProjectionConsumers {

    static final String CONSUMER_NAME = "search.projection";
    static final String GROUP = "search-service";
    static final String PRODUCTS_LISTENER = "search-products";
    static final String ORDERS_LISTENER = "search-orders";
    static final String SHIPMENTS_LISTENER = "search-shipments";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    ProjectionConsumers(EventDispatcher dispatcher, ProjectionWriter writer) {
        this.dispatcher = dispatcher;
        this.handlers = ProjectionHandlers.create(writer::applyToAliases);
    }

    @KafkaListener(id = PRODUCTS_LISTENER, groupId = GROUP, idIsGroup = false, topics = Topics.PRODUCT_EVENTS)
    void products(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }

    @KafkaListener(id = ORDERS_LISTENER, groupId = GROUP, idIsGroup = false, topics = Topics.ORDER_EVENTS)
    void orders(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }

    @KafkaListener(id = SHIPMENTS_LISTENER, groupId = GROUP, idIsGroup = false, topics = Topics.SHIPMENT_EVENTS)
    void shipments(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
