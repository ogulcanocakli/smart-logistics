package com.smartlogistics.reporting.infrastructure.messaging;

import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.reporting.application.projection.ReportingHandlers;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Canli projection tuketicileri: siparis, sevkiyat, stok ve depo olaylarini read model'e isler. Her olay inbox
 * ({@code processed_events}) uzerinden BIR KEZ islenir (stok delta'lari tekrar toplanmasin).
 */
@Component
class ProjectionConsumers {

    /** Inbox anahtari: yeniden olusturma bu on ekle baslayan kayitlari temizler. */
    static final String CONSUMER_NAME = "reporting.projection";
    static final String GROUP = "reporting-service";

    private final EventDispatcher dispatcher;
    private final EventHandlers handlers;

    ProjectionConsumers(EventDispatcher dispatcher, ReadModelRepository repository) {
        this.dispatcher = dispatcher;
        this.handlers = ReportingHandlers.create(repository);
    }

    @KafkaListener(id = "reporting-orders", groupId = GROUP, idIsGroup = false, topics = Topics.ORDER_EVENTS)
    void orders(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }

    @KafkaListener(id = "reporting-shipments", groupId = GROUP, idIsGroup = false, topics = Topics.SHIPMENT_EVENTS)
    void shipments(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }

    @KafkaListener(id = "reporting-inventory", groupId = GROUP, idIsGroup = false, topics = Topics.INVENTORY_EVENTS)
    void inventory(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }

    @KafkaListener(id = "reporting-warehouses", groupId = GROUP, idIsGroup = false, topics = Topics.WAREHOUSE_EVENTS)
    void warehouses(ConsumerRecord<String, String> record) {
        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
    }
}
