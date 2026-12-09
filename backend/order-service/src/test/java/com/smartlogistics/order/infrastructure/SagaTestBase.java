package com.smartlogistics.order.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventSerializer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Saga testleri icin ortak yardimcilar: siparis olusturma, Inventory cevaplarini simule etme, durum bekleme. */
abstract class SagaTestBase extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired EventSerializer serializer;

    protected final UUID warehouseId = UUID.randomUUID();
    protected final UUID productId = UUID.randomUUID();
    private static String storeId;

    @AfterAll
    static void closeProducer() {
        KafkaTestSupport.close();
    }

    protected synchronized String store() throws Exception {
        if (storeId == null) {
            String body = mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"SG-" + UUID.randomUUID().toString().substring(0, 8)
                                    + "\",\"name\":\"Saga Store\",\"city\":\"Izmir\"}"))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            storeId = JsonPath.read(body, "$.id");
        }
        return storeId;
    }

    protected UUID createOrder() throws Exception {
        String body = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"storeId\":\"" + store() + "\",\"warehouseId\":\"" + warehouseId + "\",\"items\":["
                                + "{\"productId\":\"" + productId + "\",\"quantity\":10,\"unit\":\"PIECE\"}]}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    /** Inventory servisinin cevabini simule eder: inventory.events'e (key = orderId) bir event yazar. */
    protected UUID reply(UUID orderId, String type, Object payload) {
        UUID eventId = UUID.randomUUID();
        replyWithId(eventId, orderId, type, payload);
        return eventId;
    }

    protected void replyWithId(UUID eventId, UUID orderId, String type, Object payload) {
        KafkaTestSupport.send(Topics.INVENTORY_EVENTS, orderId.toString(), serializer.serialize(new EventEnvelope<>(
                eventId, type, 1, "StockReservation", orderId.toString(), Instant.now(), "corr-" + orderId, null,
                "test-inventory", payload)));
    }

    protected UUID reserved(UUID orderId) {
        return reply(orderId, EventTypes.INVENTORY_RESERVED, new InventoryEvents.InventoryReserved(orderId,
                warehouseId, List.of(new InventoryEvents.Item(productId, BigDecimal.TEN))));
    }

    protected UUID reservationFailed(UUID orderId) {
        return reply(orderId, EventTypes.INVENTORY_RESERVATION_FAILED, new InventoryEvents.InventoryReservationFailed(
                orderId, warehouseId, "INSUFFICIENT_STOCK", productId, BigDecimal.TEN, new BigDecimal("3")));
    }

    protected UUID released(UUID orderId) {
        return reply(orderId, EventTypes.INVENTORY_RELEASED, new InventoryEvents.InventoryReleased(orderId,
                warehouseId, List.of(new InventoryEvents.Item(productId, BigDecimal.TEN))));
    }

    /** Rezervasyon hic olusmamisken verilen bos onay (warehouseId null, items bos). */
    protected UUID releasedNothing(UUID orderId) {
        return reply(orderId, EventTypes.INVENTORY_RELEASED, new InventoryEvents.InventoryReleased(orderId, null,
                List.of()));
    }

    // ------------------------------------------------------------ Shipment Service cevaplari (simule)

    private void shipmentEvent(String key, String type, String aggregateId, Object payload) {
        KafkaTestSupport.send(Topics.SHIPMENT_EVENTS, key, serializer.serialize(new EventEnvelope<>(UUID.randomUUID(),
                type, 1, "Shipment", aggregateId, Instant.now(), null, null, "test-shipment", payload)));
    }

    protected UUID shipmentCreated(UUID orderId) {
        UUID shipmentId = UUID.randomUUID();
        shipmentCreated(orderId, shipmentId);
        return shipmentId;
    }

    protected void shipmentCreated(UUID orderId, UUID shipmentId) {
        shipmentEvent(shipmentId.toString(), EventTypes.SHIPMENT_CREATED, shipmentId.toString(),
                new ShipmentEvents.ShipmentCreated(shipmentId, "SHP-TEST", orderId, warehouseId, "ORD-TEST", null));
    }

    protected void shipmentCreationFailed(UUID orderId) {
        shipmentEvent(orderId.toString(), EventTypes.SHIPMENT_CREATION_FAILED, orderId.toString(),
                new ShipmentEvents.ShipmentCreationFailed(orderId, "CAPACITY_EXCEEDED", "total quantity 99999"));
    }

    protected void shipmentDispatched(UUID orderId, UUID shipmentId) {
        shipmentEvent(shipmentId.toString(), EventTypes.SHIPMENT_DISPATCHED, shipmentId.toString(),
                new ShipmentEvents.ShipmentDispatched(shipmentId, orderId, "TestCarrier", "34 ABC 123", 3, Instant.now()));
    }

    protected void shipmentDelivered(UUID orderId, UUID shipmentId) {
        shipmentEvent(shipmentId.toString(), EventTypes.SHIPMENT_DELIVERED, shipmentId.toString(),
                new ShipmentEvents.ShipmentDelivered(shipmentId, orderId, "Store Manager", Instant.now()));
    }

    protected void awaitSagaStep(UUID orderId, String step) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(saga(orderId)).containsEntry("step", step));
    }

    /** CONFIRMED + sevkiyat planlandi (saga FULFILLMENT): hazirlik adimlarina hazir siparis. */
    protected UUID confirmedWithShipment(UUID orderId) {
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");
        UUID shipmentId = shipmentCreated(orderId);
        awaitSagaStep(orderId, "FULFILLMENT");
        return shipmentId;
    }

    protected String statusOf(UUID orderId) {
        return jdbc.sql("SELECT status FROM orders WHERE id = :id").param("id", orderId).query(String.class)
                .optional().orElse(null);
    }

    protected void awaitStatus(UUID orderId, String expected) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo(expected));
    }

    protected void awaitProcessed(UUID eventId) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single()).isEqualTo(1));
    }

    protected Map<String, Object> saga(UUID orderId) {
        return jdbc.sql("SELECT step, status, deadline_at FROM saga_instances WHERE order_id = :id")
                .param("id", orderId).query().singleRow();
    }

    /** order.events'te bu siparisin event turleri, yayin sirasiyla. */
    protected List<String> publishedTypes(UUID orderId, int expectedAtLeast) {
        List<ConsumerRecord<String, String>> records = KafkaTestSupport.collect(Topics.ORDER_EVENTS,
                r -> orderId.toString().equals(r.key()), expectedAtLeast, Duration.ofSeconds(1));
        return records.stream().map(r -> (String) JsonPath.read(r.value(), "$.eventType")).toList();
    }

    protected List<ConsumerRecord<String, String>> published(UUID orderId, String type, int expectedAtLeast) {
        return KafkaTestSupport.collect(Topics.ORDER_EVENTS, r -> orderId.toString().equals(r.key())
                && type.equals(JsonPath.read(r.value(), "$.eventType")), expectedAtLeast, Duration.ofSeconds(1));
    }

    /** Gecmis kesintisiz bir zincir olmali: ilk from null, her from bir oncekinin to'su. */
    protected void assertHistoryIsAContinuousChain(UUID orderId) {
        List<Map<String, Object>> rows = jdbc.sql("SELECT from_status, to_status, actor FROM order_status_history "
                + "WHERE order_id = :id ORDER BY seq").param("id", orderId).query().listOfRows();
        assertThat(rows).isNotEmpty();
        assertThat(rows.get(0).get("from_status")).isNull();
        for (int i = 1; i < rows.size(); i++) {
            assertThat(rows.get(i).get("from_status")).as("history link " + i).isEqualTo(rows.get(i - 1).get("to_status"));
        }
    }

    protected List<String> historyTargets(UUID orderId) {
        return jdbc.sql("SELECT to_status FROM order_status_history WHERE order_id = :id ORDER BY seq")
                .param("id", orderId).query(String.class).list();
    }

    protected long dltCount(UUID orderId) {
        return KafkaTestSupport.collect(Topics.INVENTORY_EVENTS + Topics.DLT_SUFFIX,
                r -> orderId.toString().equals(r.key()), 1, Duration.ofMillis(1500)).size();
    }

    /** Dinleyici grubunun partition'lari aldigindan emin olmak icin: bilinmeyen siparise bir event gonderip isle. */
    protected void warmUpConsumer() {
        UUID eventId = reply(UUID.randomUUID(), EventTypes.INVENTORY_RELEASED,
                new InventoryEvents.InventoryReleased(UUID.randomUUID(), null, List.of()));
        awaitProcessed(eventId);
    }
}
