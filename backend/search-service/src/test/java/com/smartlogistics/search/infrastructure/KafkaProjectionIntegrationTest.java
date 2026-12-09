package com.smartlogistics.search.infrastructure;

import com.smartlogistics.events.Topics;
import com.smartlogistics.search.AbstractIntegrationTest;
import com.smartlogistics.search.EsTestClient;
import com.smartlogistics.search.TestEvents;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Canli Kafka tuketicileri: gercek Kafka + Elasticsearch ile olaylardan indekse uctan uca. */
@SpringBootTest(properties = {"search.index.init-attempts=3", "search.index.init-delay=1s"})
@Import(com.smartlogistics.security.testing.TestSecurityConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaProjectionIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired KafkaTemplate<String, String> kafka;

    @BeforeEach
    void clean() {
        EsTestClient.clearAll();
    }

    private void send(String topic, String key, String json) throws Exception {
        kafka.send(topic, key, json).get(10, TimeUnit.SECONDS);
    }

    private JsonNode awaitDoc(String alias, UUID id) {
        return await().atMost(30, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(300))
                .until(() -> EsTestClient.source(alias, id.toString()), doc -> doc != null);
    }

    @Test
    void productOrderAndShipmentEventsAreProjectedFromTheirTopics() throws Exception {
        UUID product = UUID.randomUUID(), order = UUID.randomUUID(), shipment = UUID.randomUUID();
        UUID store = UUID.randomUUID(), wh = UUID.randomUUID();

        send(Topics.PRODUCT_EVENTS, product.toString(),
                TestEvents.json(TestEvents.productCreated(product, "KAF-1", "8690000000123", "Kafka Widget", null, T0)));
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderCreated(order, "ORD-K1", store, wh, product, "2", T0)));
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderConfirmed(order, "ORD-K1", store, wh, "Kadikoy", T0.plusSeconds(1))));
        send(Topics.SHIPMENT_EVENTS, shipment.toString(),
                TestEvents.json(TestEvents.shipmentCreated(shipment, "SHP-K1", order, "ORD-K1", wh, store, T0.plusSeconds(2))));
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderReady(order, "ORD-K1", shipment, T0.plusSeconds(3))));

        assertThat(awaitDoc("products", product).path("name").asString()).isEqualTo("Kafka Widget");
        await().atMost(30, TimeUnit.SECONDS).ignoreExceptionsInstanceOf(NullPointerException.class).untilAsserted(() -> {
            assertThat(EsTestClient.source("orders", order.toString()).path("status").asString())
                    .isEqualTo("READY_FOR_SHIPMENT");
            assertThat(EsTestClient.source("shipments", shipment.toString()).path("status").asString()).isEqualTo("READY");
        });
        assertThat(EsTestClient.source("shipments", shipment.toString()).path("shipmentNumber").asString()).isEqualTo("SHP-K1");
    }

    @Test
    void aBrokenMessageIsDeadLetteredAndTheStreamKeepsFlowing() throws Exception {
        String marker = "{broken-" + UUID.randomUUID() + "";
        UUID order = UUID.randomUUID(), store = UUID.randomUUID();
        send(Topics.ORDER_EVENTS, order.toString(), marker);
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderCreated(order, "ORD-K2", store, UUID.randomUUID(), UUID.randomUUID(), "1", T0)));

        assertThat(awaitDoc("orders", order).path("orderNumber").asString()).isEqualTo("ORD-K2");
        assertThat(readTopic(Topics.ORDER_EVENTS + Topics.DLT_SUFFIX, marker))
                .as("the unreadable message ended up in order.events.DLT").isNotEmpty();
    }

    private List<ConsumerRecord<String, String>> readTopic(String topic, String contains) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "test-reader-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> found = new java.util.ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline && found.isEmpty()) {
                consumer.poll(Duration.ofMillis(300)).forEach(r -> {
                    if (r.value() != null && r.value().contains(contains)) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }
}
