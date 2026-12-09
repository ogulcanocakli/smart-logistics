package com.smartlogistics.reporting.infrastructure;

import com.smartlogistics.events.Topics;
import com.smartlogistics.reporting.AbstractIntegrationTest;
import com.smartlogistics.reporting.TestEvents;
import com.smartlogistics.reporting.application.projection.RebuildInProgressException;
import com.smartlogistics.reporting.application.projection.RebuildService;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Canli tuketiciler ve yeniden olusturma: gercek Kafka + PostgreSQL ile. */
@SpringBootTest
@Import(com.smartlogistics.security.testing.TestSecurityConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaReportingIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired RebuildService rebuild;
    @Autowired ReadModelRepository repository;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void settle() {
        await().atMost(60, TimeUnit.SECONDS).until(() -> !rebuild.isRunning());
    }

    private void send(String topic, String key, String json) throws Exception {
        kafka.send(topic, key, json).get(10, TimeUnit.SECONDS);
    }

    private long count(String table, String where) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + where).query(Long.class).single();
    }

    private RebuildService.Status awaitFinished() {
        return await().atMost(90, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(300))
                .until(rebuild::status, s -> s.state() == RebuildService.State.COMPLETED || s.state() == RebuildService.State.FAILED);
    }

    /** Dort topic'e olay uretir ve canli tuketicilerin isleyisini bekler; kimlikleri dondurur. */
    private record Seed(UUID order, UUID shipment, UUID warehouse, UUID product) {
    }

    private Seed seed(String tag) throws Exception {
        UUID order = UUID.randomUUID(), shipment = UUID.randomUUID(), wh = UUID.randomUUID(), product = UUID.randomUUID();
        UUID store = UUID.randomUUID();
        send(Topics.WAREHOUSE_EVENTS, wh.toString(), TestEvents.json(TestEvents.warehouseCreated(wh, "WH-" + tag, "DC " + tag, "Istanbul", T0)));
        send(Topics.INVENTORY_EVENTS, wh + ":" + product, TestEvents.json(TestEvents.stockAdjusted(wh, product, "100", T0)));
        send(Topics.INVENTORY_EVENTS, order.toString(), TestEvents.json(TestEvents.reserved(order, wh, product, "30", T0.plusSeconds(1))));
        send(Topics.ORDER_EVENTS, order.toString(), TestEvents.json(TestEvents.orderCreated(order, "ORD-" + tag, store, wh, "30", T0)));
        send(Topics.ORDER_EVENTS, order.toString(), TestEvents.json(TestEvents.orderConfirmed(order, "ORD-" + tag, store, wh, T0.plusSeconds(2))));
        send(Topics.SHIPMENT_EVENTS, shipment.toString(), TestEvents.json(TestEvents.shipmentCreated(shipment, "SHP-" + tag, order, wh, store, T0.plusSeconds(3))));
        send(Topics.SHIPMENT_EVENTS, shipment.toString(), TestEvents.json(TestEvents.shipmentDispatched(shipment, order, "Carrier " + tag, T0.plusSeconds(60))));
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(count("order_facts", "order_id = '" + order + "' AND status = 'CONFIRMED'")).isEqualTo(1);
            assertThat(count("shipment_facts", "shipment_id = '" + shipment + "' AND status = 'DISPATCHED'")).isEqualTo(1);
            assertThat(count("warehouse_refs", "warehouse_id = '" + wh + "'")).isEqualTo(1);
            assertThat(reserved(wh, product)).isEqualByComparingTo("30");
        });
        return new Seed(order, shipment, wh, product);
    }

    private BigDecimal reserved(UUID wh, UUID product) {
        return jdbc.sql("SELECT coalesce(max(reserved), 0) FROM stock_levels WHERE warehouse_id = :w AND product_id = :p")
                .param("w", wh).param("p", product).query(BigDecimal.class).single();
    }

    private BigDecimal onHand(UUID wh, UUID product) {
        return jdbc.sql("SELECT coalesce(max(on_hand), 0) FROM stock_levels WHERE warehouse_id = :w AND product_id = :p")
                .param("w", wh).param("p", product).query(BigDecimal.class).single();
    }

    @Test
    void eventsFromAllFourTopicsReachTheReadModel() throws Exception {
        Seed seed = seed("K1");

        assertThat(onHand(seed.warehouse(), seed.product())).isEqualByComparingTo("100");
        assertThat(count("order_facts", "order_id = '" + seed.order() + "' AND item_count = 2")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT carrier FROM shipment_facts WHERE shipment_id = :s").param("s", seed.shipment())
                .query(String.class).single()).isEqualTo("Carrier K1");
    }

    @Test
    void theReadModelIsRebuiltFromKafkaAfterItWasWipedWithIdenticalNumbers() throws Exception {
        Seed seed = seed("R1");
        repository.clearAll("reporting"); // felaket: read model tamamen kayboldu
        assertThat(count("order_facts", "true")).isZero();

        rebuild.start();
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(status.processed().get(Topics.ORDER_EVENTS)).isGreaterThanOrEqualTo(2);
        assertThat(status.processed().get(Topics.INVENTORY_EVENTS)).isGreaterThanOrEqualTo(2);
        assertThat(count("order_facts", "order_id = '" + seed.order() + "' AND status = 'CONFIRMED'")).isEqualTo(1);
        assertThat(count("shipment_facts", "shipment_id = '" + seed.shipment() + "' AND status = 'DISPATCHED'")).isEqualTo(1);
        // delta tabanli stok TEKRAR TOPLANMAMALI (rebuild + canli tuketici ust uste bindi): inbox eler
        assertThat(onHand(seed.warehouse(), seed.product())).isEqualByComparingTo("100");
        assertThat(reserved(seed.warehouse(), seed.product())).isEqualByComparingTo("30");
    }

    @Test
    void rebuildingTwiceInARowKeepsTheStockExactlyTheSame() throws Exception {
        Seed seed = seed("R2");

        for (int i = 0; i < 2; i++) {
            rebuild.start();
            assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);
        }

        assertThat(onHand(seed.warehouse(), seed.product())).isEqualByComparingTo("100");
        assertThat(reserved(seed.warehouse(), seed.product())).isEqualByComparingTo("30");
    }

    @Test
    void eventsPublishedWhileRebuildingAreNotLostAndLiveConsumersResume() throws Exception {
        Seed seed = seed("R3");
        List<UUID> during = new ArrayList<>();

        rebuild.start();
        for (int i = 0; i < 25; i++) {
            UUID order = UUID.randomUUID();
            during.add(order);
            send(Topics.ORDER_EVENTS, order.toString(), TestEvents.json(
                    TestEvents.orderCreated(order, "ORD-LIVE-" + i, UUID.randomUUID(), seed.warehouse(), "1", T0.plusSeconds(100 + i))));
        }
        assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);

        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
            for (UUID order : during) {
                assertThat(count("order_facts", "order_id = '" + order + "'")).as("order %s", order).isEqualTo(1);
            }
        });
        UUID after = UUID.randomUUID();
        send(Topics.ORDER_EVENTS, after.toString(), TestEvents.json(
                TestEvents.orderCreated(after, "ORD-AFTER", UUID.randomUUID(), seed.warehouse(), "1", T0.plusSeconds(500))));
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertThat(count("order_facts", "order_id = '" + after + "'")).isEqualTo(1));
        assertThat(onHand(seed.warehouse(), seed.product())).isEqualByComparingTo("100");
    }

    @Test
    void aSecondRebuildCannotStartWhileOneIsRunning() throws Exception {
        seed("R4");

        rebuild.start();
        assertThat(rebuild.isRunning()).isTrue();
        assertThatThrownBy(rebuild::start).isInstanceOf(RebuildInProgressException.class);

        assertThat(awaitFinished().state()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(rebuild.isRunning()).isFalse();
    }

    @Test
    void unreadableMessagesAreSkippedAndCounted() throws Exception {
        Seed seed = seed("R5");
        send(Topics.ORDER_EVENTS, UUID.randomUUID().toString(), "{definitely not an event");
        send(Topics.INVENTORY_EVENTS, UUID.randomUUID().toString(),
                "{\"eventId\":\"" + UUID.randomUUID() + "\",\"eventType\":\"StockAdjusted\",\"eventVersion\":99,\"payload\":{}}");

        rebuild.start();
        RebuildService.Status status = awaitFinished();

        assertThat(status.state()).as(status.error()).isEqualTo(RebuildService.State.COMPLETED);
        assertThat(status.skipped()).isGreaterThanOrEqualTo(2);
        assertThat(count("order_facts", "order_id = '" + seed.order() + "'")).isEqualTo(1);
    }
}
