package com.smartlogistics.search.infrastructure;

import com.smartlogistics.events.Topics;
import com.smartlogistics.search.AbstractIntegrationTest;
import com.smartlogistics.search.EsTestClient;
import com.smartlogistics.search.TestEvents;
import com.smartlogistics.search.application.projection.RebuildInProgressException;
import com.smartlogistics.search.application.projection.RebuildService;
import com.smartlogistics.search.infrastructure.elasticsearch.ElasticsearchGateway;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Blueprint test #10: "Elasticsearch index'i yeniden olusturulabilir". Indeksler tamamen silinir, Kafka olaylarindan
 * yeniden kurulur, arama sonuclari geri gelir.
 */
@SpringBootTest(properties = {"search.index.init-attempts=3", "search.index.init-delay=1s"})
@Import(com.smartlogistics.security.testing.TestSecurityConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RebuildIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired RebuildService rebuild;
    @Autowired IndexManager indexManager;
    @Autowired ElasticsearchGateway es;
    @Autowired KafkaTemplate<String, String> kafka;

    @BeforeEach
    void settle() {
        await().atMost(60, TimeUnit.SECONDS).until(() -> rebuild.status().state() != RebuildService.State.RUNNING);
        EsTestClient.clearAll();
    }

    private void send(String topic, String key, String json) throws Exception {
        kafka.send(topic, key, json).get(10, TimeUnit.SECONDS);
    }

    private RebuildService.Status awaitFinished() {
        return await().atMost(90, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(300))
                .until(rebuild::status, s -> s.state() == RebuildService.State.COMPLETED || s.state() == RebuildService.State.FAILED);
    }

    private List<String> physical(IndexEntity entity) {
        return es.aliasIndices(entity.alias());
    }

    /** Uc turde de olay uretir ve canli tuketicilerin indekslemesini bekler. */
    private UUID[] seed(String tag) throws Exception {
        UUID product = UUID.randomUUID(), order = UUID.randomUUID(), shipment = UUID.randomUUID();
        UUID store = UUID.randomUUID(), wh = UUID.randomUUID();
        send(Topics.PRODUCT_EVENTS, product.toString(),
                TestEvents.json(TestEvents.productCreated(product, "RB-" + tag, null, "Rebuild Product " + tag, null, T0)));
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderCreated(order, "ORD-" + tag, store, wh, product, "2", T0)));
        send(Topics.ORDER_EVENTS, order.toString(),
                TestEvents.json(TestEvents.orderConfirmed(order, "ORD-" + tag, store, wh, "Kadikoy", T0.plusSeconds(1))));
        send(Topics.SHIPMENT_EVENTS, shipment.toString(),
                TestEvents.json(TestEvents.shipmentCreated(shipment, "SHP-" + tag, order, "ORD-" + tag, wh, store, T0.plusSeconds(2))));
        send(Topics.SHIPMENT_EVENTS, shipment.toString(),
                TestEvents.json(TestEvents.shipmentDispatched(shipment, order, "Carrier " + tag, "34 RB 001", T0.plusSeconds(3))));
        await().atMost(30, TimeUnit.SECONDS).ignoreExceptionsInstanceOf(NullPointerException.class).untilAsserted(() -> {
            assertThat(EsTestClient.source("products", product.toString())).isNotNull();
            assertThat(EsTestClient.source("orders", order.toString())).isNotNull();
            assertThat(EsTestClient.source("shipments", shipment.toString()).path("status").asString()).isEqualTo("DISPATCHED");
        });
        return new UUID[] {product, order, shipment};
    }

    @Test
    void deletedIndexesAreRebuiltFromKafkaEventsAndSearchWorksAgain() throws Exception {
        UUID[] ids = seed("A");

        // Felaket: tum fiziksel indeksler silinir, bos olarak yeniden kurulur
        for (IndexEntity entity : IndexEntity.values()) {
            physical(entity).forEach(es::deleteIndex);
        }
        indexManager.ensureAliases();
        List<String> emptyOrders = physical(IndexEntity.ORDERS);
        assertThat(EsTestClient.count("orders")).isZero();
        assertThat(EsTestClient.count("products")).isZero();

        rebuild.start();
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(status.processed().get(Topics.PRODUCT_EVENTS)).isGreaterThanOrEqualTo(1);
        assertThat(status.processed().get(Topics.ORDER_EVENTS)).isGreaterThanOrEqualTo(2);
        assertThat(status.processed().get(Topics.SHIPMENT_EVENTS)).isGreaterThanOrEqualTo(2);
        assertThat(physical(IndexEntity.ORDERS)).as("alias moved to a new physical index").isNotEqualTo(emptyOrders)
                .allSatisfy(name -> assertThat(name).startsWith("orders-v1-"));
        assertThat(es.aliasIndices("orders")).hasSize(1);
        assertThat(EsTestClient.source("products", ids[0].toString()).path("name").asString()).isEqualTo("Rebuild Product A");
        assertThat(EsTestClient.source("orders", ids[1].toString()).path("status").asString()).isEqualTo("CONFIRMED");
        assertThat(EsTestClient.source("orders", ids[1].toString()).path("items")).hasSize(1);
        JsonNodeAssert.shipment(EsTestClient.source("shipments", ids[2].toString()));
    }

    private static final class JsonNodeAssert {
        static void shipment(tools.jackson.databind.JsonNode doc) {
            assertThat(doc.path("status").asString()).isEqualTo("DISPATCHED");
            assertThat(doc.path("shipmentNumber").asString()).isEqualTo("SHP-A");
            assertThat(doc.path("carrier").asString()).isEqualTo("Carrier A");
        }
    }

    @Test
    void searchKeepsWorkingDuringARebuildAndOldIndexesAreDeletedAfterTheSwap() throws Exception {
        UUID[] ids = seed("B");
        List<String> before = physical(IndexEntity.PRODUCTS);

        rebuild.start();
        // Yeniden olusturma suruyorken alias eski indekse isaret eder ve cevap verir
        assertThat(EsTestClient.source("products", ids[0].toString())).isNotNull();
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(physical(IndexEntity.PRODUCTS)).isNotEqualTo(before);
        for (String old : before) {
            assertThat(EsTestClient.call("HEAD", "/" + old, null)).as("old index " + old + " is gone").isEmpty();
            assertThat(EsTestClient.call("GET", "/" + old + "/_count", null)).contains("index_not_found_exception");
        }
        assertThat(EsTestClient.source("products", ids[0].toString())).isNotNull();
    }

    @Test
    void eventsPublishedWhileRebuildingEndUpInTheNewIndexes() throws Exception {
        seed("C");
        List<UUID> during = new ArrayList<>();

        rebuild.start();
        for (int i = 0; i < 30; i++) { // yeniden olusturma suruyorken canli trafik
            UUID p = UUID.randomUUID();
            during.add(p);
            send(Topics.PRODUCT_EVENTS, p.toString(),
                    TestEvents.json(TestEvents.productCreated(p, "LIVE-" + i, null, "Live Product " + i, null, T0.plusSeconds(10 + i))));
        }
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        await().atMost(30, TimeUnit.SECONDS).ignoreExceptionsInstanceOf(NullPointerException.class).untilAsserted(() -> {
            for (UUID p : during) {
                assertThat(EsTestClient.source("products", p.toString())).as("product %s", p).isNotNull();
            }
        });
    }

    @Test
    void liveConsumersAreResumedAfterTheRebuild() throws Exception {
        seed("D");
        rebuild.start();
        assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);

        UUID product = UUID.randomUUID();
        send(Topics.PRODUCT_EVENTS, product.toString(),
                TestEvents.json(TestEvents.productCreated(product, "AFTER-1", null, "After Rebuild", null, T0.plusSeconds(500))));

        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(EsTestClient.source("products", product.toString())).isNotNull());
    }

    @Test
    void aSecondRebuildCannotStartWhileOneIsRunning() throws Exception {
        seed("E");

        rebuild.start();
        assertThatThrownBy(rebuild::start).isInstanceOf(RebuildInProgressException.class);

        assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);
        rebuild.start(); // bitince yeniden baslatilabilir
        assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);
    }

    @Test
    void unreadableMessagesAreSkippedAndCountedInsteadOfAbortingTheRebuild() throws Exception {
        UUID[] ids = seed("F");
        send(Topics.ORDER_EVENTS, UUID.randomUUID().toString(), "{definitely not an event");
        send(Topics.SHIPMENT_EVENTS, UUID.randomUUID().toString(),
                "{\"eventId\":\"" + UUID.randomUUID() + "\",\"eventType\":\"ShipmentCreated\",\"eventVersion\":99,\"payload\":{}}");

        rebuild.start();
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(status.skipped()).isGreaterThanOrEqualTo(2);
        assertThat(EsTestClient.source("orders", ids[1].toString())).isNotNull();
    }
}
