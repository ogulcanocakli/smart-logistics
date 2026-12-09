package com.smartlogistics.reporting.infrastructure;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.reporting.AbstractIntegrationTest;
import com.smartlogistics.reporting.TestEvents;
import com.smartlogistics.reporting.application.projection.ReportingHandlers;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Read model'in gercek PostgreSQL uzerindeki davranisi: sira bagimsizlik, inbox ile tekrar elenmesi, stok delta'lari. */
class ReadModelIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired EventDispatcher dispatcher;
    @Autowired ReadModelRepository repository;
    @Autowired JdbcClient jdbc;

    private EventHandlers handlers;

    @BeforeEach
    void clean() {
        repository.clearAll("reporting");
        handlers = ReportingHandlers.create(repository);
    }

    private boolean deliver(EventEnvelope<?> envelope) {
        return dispatcher.dispatch("reporting.projection", TestEvents.json(envelope), handlers);
    }

    private Map<String, Object> order(UUID id) {
        return jdbc.sql("SELECT * FROM order_facts WHERE order_id = :id").param("id", id).query().singleRow();
    }

    private Instant instant(Object ts) {
        return ts instanceof java.sql.Timestamp t ? t.toInstant() : ((OffsetDateTime) ts).toInstant();
    }

    @Test
    void anOrderRowIsAssembledFromItsLifecycleEvents() {
        UUID id = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), shipment = UUID.randomUUID();

        deliver(TestEvents.orderCreated(id, "ORD-1", store, wh, "4", T0));
        deliver(TestEvents.orderConfirmed(id, "ORD-1", store, wh, T0.plusSeconds(60)));
        deliver(TestEvents.orderReady(id, "ORD-1", shipment, T0.plusSeconds(120)));
        deliver(TestEvents.orderShipped(id, "ORD-1", shipment, store, T0.plusSeconds(180)));
        deliver(TestEvents.orderDelivered(id, "ORD-1", shipment, store, T0.plusSeconds(240)));

        Map<String, Object> row = order(id);
        assertThat(row).containsEntry("status", "DELIVERED").containsEntry("status_rank", 6)
                .containsEntry("order_number", "ORD-1").containsEntry("item_count", 2);
        assertThat((BigDecimal) row.get("total_quantity")).isEqualByComparingTo("5");
        assertThat(instant(row.get("created_at"))).isEqualTo(T0);
        assertThat(instant(row.get("confirmed_at"))).isEqualTo(T0.plusSeconds(60));
        assertThat(instant(row.get("delivered_at"))).isEqualTo(T0.plusSeconds(240));
        assertThat(row.get("terminated_at")).isNull();
    }

    @Test
    void lifecycleEventsInAnyOrderConvergeToTheSameRow() {
        UUID id = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), shipment = UUID.randomUUID();

        deliver(TestEvents.orderDelivered(id, "ORD-2", shipment, store, T0.plusSeconds(240)));
        deliver(TestEvents.orderShipped(id, "ORD-2", shipment, store, T0.plusSeconds(180)));
        deliver(TestEvents.orderConfirmed(id, "ORD-2", store, wh, T0.plusSeconds(60)));
        deliver(TestEvents.orderCreated(id, "ORD-2", store, wh, "4", T0));

        Map<String, Object> row = order(id);
        assertThat(row).containsEntry("status", "DELIVERED").containsEntry("status_rank", 6)
                .containsEntry("item_count", 2).containsEntry("order_number", "ORD-2");
        assertThat(instant(row.get("created_at"))).isEqualTo(T0);
        assertThat(instant(row.get("shipped_at"))).isEqualTo(T0.plusSeconds(180));
        assertThat(instant(row.get("event_at"))).isEqualTo(T0.plusSeconds(240));
    }

    @Test
    void failedAndCancelledOrdersRecordWhenAndWhyTheyEnded() {
        UUID failed = UUID.randomUUID(), cancelled = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID();
        deliver(TestEvents.orderCreated(failed, "ORD-F", store, wh, "1", T0));
        deliver(TestEvents.orderFailed(failed, "ORD-F", store, T0.plusSeconds(5)));
        deliver(TestEvents.orderCreated(cancelled, "ORD-C", store, wh, "1", T0));
        deliver(TestEvents.orderCancelled(cancelled, "ORD-C", store, T0.plusSeconds(9)));

        assertThat(order(failed)).containsEntry("status", "FAILED").containsEntry("failure_reason", "INSUFFICIENT_STOCK");
        assertThat(instant(order(failed).get("terminated_at"))).isEqualTo(T0.plusSeconds(5));
        assertThat(order(cancelled)).containsEntry("status", "CANCELLED").containsEntry("failure_reason", "customer");
    }

    @Test
    void theSameEventDeliveredTwiceIsAppliedOnlyOnce() {
        UUID wh = UUID.randomUUID(), product = UUID.randomUUID();
        EventEnvelope<?> adjust = TestEvents.stockAdjusted(wh, product, "10", T0);

        assertThat(deliver(adjust)).isTrue();
        assertThat(deliver(adjust)).as("duplicate (same eventId)").isFalse();
        assertThat(deliver(adjust)).isFalse();

        assertThat(jdbc.sql("SELECT on_hand FROM stock_levels WHERE warehouse_id = :w AND product_id = :p")
                .param("w", wh).param("p", product).query(BigDecimal.class).single()).isEqualByComparingTo("10");
    }

    @Test
    void stockDeltasCommuteSoReleaseBeforeReserveStillConverges() {
        UUID wh = UUID.randomUUID(), product = UUID.randomUUID(), order = UUID.randomUUID();

        deliver(TestEvents.released(order, wh, product, "4", T0.plusSeconds(10))); // reserve'den once geldi
        deliver(TestEvents.stockAdjusted(wh, product, "20", T0));
        assertThat(reserved(wh, product)).as("transiently negative").isEqualByComparingTo("-4");
        deliver(TestEvents.reserved(order, wh, product, "4", T0.plusSeconds(5)));
        deliver(TestEvents.stockAdjusted(wh, product, "-5", T0.plusSeconds(20)));

        assertThat(reserved(wh, product)).isEqualByComparingTo("0");
        assertThat(jdbc.sql("SELECT on_hand FROM stock_levels WHERE warehouse_id = :w").param("w", wh)
                .query(BigDecimal.class).single()).isEqualByComparingTo("15");
    }

    private BigDecimal reserved(UUID wh, UUID product) {
        return jdbc.sql("SELECT reserved FROM stock_levels WHERE warehouse_id = :w AND product_id = :p")
                .param("w", wh).param("p", product).query(BigDecimal.class).single();
    }

    @Test
    void theEmptyReleaseAcknowledgementOfTheSagaChangesNothing() {
        deliver(TestEvents.releasedAck(UUID.randomUUID(), T0));

        assertThat(jdbc.sql("SELECT count(*) FROM stock_levels").query(Long.class).single()).isZero();
    }

    @Test
    void theNewestWarehouseImageWinsAndStaleEventsAreIgnored() {
        UUID wh = UUID.randomUUID();

        deliver(TestEvents.warehouseUpdated(wh, "WH-1", "Istanbul DC (maintenance)", "Istanbul", T0.plusSeconds(10)));
        deliver(TestEvents.warehouseCreated(wh, "WH-1", "Istanbul DC", "Istanbul", T0)); // eski

        Map<String, Object> row = jdbc.sql("SELECT * FROM warehouse_refs WHERE warehouse_id = :w").param("w", wh).query().singleRow();
        assertThat(row).containsEntry("name", "Istanbul DC (maintenance)").containsEntry("status", "MAINTENANCE");
    }

    @Test
    void theCheckpointTracksTheNewestAppliedEventNotTheLastArrived() {
        UUID wh = UUID.randomUUID();
        deliver(TestEvents.warehouseCreated(wh, "WH-1", "DC", "Istanbul", T0.plusSeconds(100)));
        deliver(TestEvents.warehouseUpdated(wh, "WH-1", "DC", "Istanbul", T0.plusSeconds(50)));

        assertThat(jdbc.sql("SELECT last_event_at FROM projection_checkpoint WHERE name = 'projection'")
                .query(OffsetDateTime.class).single().toInstant()).isEqualTo(T0.plusSeconds(100));
    }

    @Test
    void shipmentFactsCarryTimesCarrierAndStore() {
        UUID shipment = UUID.randomUUID(), order = UUID.randomUUID(), wh = UUID.randomUUID(), store = UUID.randomUUID();

        deliver(TestEvents.shipmentDelivered(shipment, order, T0.plusSeconds(7200)));
        deliver(TestEvents.shipmentDispatched(shipment, order, "Blue Cargo", T0.plusSeconds(3600)));
        deliver(TestEvents.shipmentCreated(shipment, "SHP-1", order, wh, store, T0));

        Map<String, Object> row = jdbc.sql("SELECT * FROM shipment_facts WHERE shipment_id = :s").param("s", shipment)
                .query().singleRow();
        assertThat(row).containsEntry("status", "DELIVERED").containsEntry("carrier", "Blue Cargo")
                .containsEntry("shipment_number", "SHP-1").containsEntry("package_count", 2);
        assertThat(row.get("store_id")).isEqualTo(store);
        assertThat(instant(row.get("created_at"))).isEqualTo(T0);
        assertThat(instant(row.get("dispatched_at"))).isEqualTo(T0.plusSeconds(3600));
        assertThat(instant(row.get("delivered_at"))).isEqualTo(T0.plusSeconds(7200));
    }

    @Test
    void anOrderReadyEventAlsoMarksTheShipmentReady() {
        UUID order = UUID.randomUUID(), shipment = UUID.randomUUID();

        deliver(TestEvents.orderReady(order, "ORD-R", shipment, T0));

        assertThat(jdbc.sql("SELECT status FROM shipment_facts WHERE shipment_id = :s").param("s", shipment)
                .query(String.class).single()).isEqualTo("READY");
        assertThat(List.of(order(order).get("status"))).containsExactly("READY_FOR_SHIPMENT");
    }
}
