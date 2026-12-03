package com.smartlogistics.shipment.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.shipment.application.command.DeliverCommand;
import com.smartlogistics.shipment.application.command.DispatchCommand;
import com.smartlogistics.shipment.application.service.ShipmentService;
import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Siparis saga'sinin Shipment adimi, gercek Kafka + PostgreSQL + MongoDB uzerinde: OrderConfirmed -> ShipmentCreated /
 * ShipmentCreationFailed, OrderReadyForShipment -> READY, OrderCancellationRequested -> CANCELLED ve sevk/teslim
 * event'lerinin yayinlanmasi.
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {
        "shipment.max-total-quantity=100",
        "messaging.outbox.relay.poll-interval=100ms",
        "messaging.outbox.min-backoff=200ms",
        "messaging.outbox.max-backoff=1s",
        "messaging.consumer.max-retries=2",
        "messaging.consumer.initial-interval=50ms",
        "messaging.consumer.max-interval=200ms",
        "spring.kafka.consumer.group-id=shipment-saga-test"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ShipmentSagaIntegrationTest extends AbstractIntegrationTest {

    @Autowired EventSerializer serializer;
    @Autowired ShipmentRepository repository;
    @Autowired ShipmentService shipmentService;
    @Autowired JdbcClient jdbc;

    @AfterAll
    static void closeProducer() {
        KafkaTestSupport.close();
    }

    private UUID warehouseId;

    @BeforeEach
    void ids() {
        warehouseId = UUID.randomUUID();
    }

    // ------------------------------------------------------------------ yardimcilar

    private UUID send(UUID orderId, String type, int version, Object payload) {
        UUID eventId = UUID.randomUUID();
        sendWithId(eventId, orderId, type, version, payload);
        return eventId;
    }

    private void sendWithId(UUID eventId, UUID orderId, String type, int version, Object payload) {
        KafkaTestSupport.send(Topics.ORDER_EVENTS, orderId.toString(), serializer.serialize(new EventEnvelope<>(eventId,
                type, version, "Order", orderId.toString(), Instant.now(), "corr-" + orderId, null, "test-order", payload)));
    }

    private OrderEvents.OrderConfirmed confirmed(UUID orderId, String quantity) {
        return new OrderEvents.OrderConfirmed(orderId, "ORD-" + orderId.toString().substring(0, 8), warehouseId,
                UUID.randomUUID(), "ST-9", "Besiktas Magaza", "Istanbul",
                List.of(new OrderEvents.OrderItem(UUID.randomUUID(), new BigDecimal(quantity), "PIECE")));
    }

    private UUID sendConfirmed(UUID orderId, String quantity) {
        return send(orderId, EventTypes.ORDER_CONFIRMED, 1, confirmed(orderId, quantity));
    }

    private UUID sendReady(UUID orderId) {
        return send(orderId, EventTypes.ORDER_READY_FOR_SHIPMENT, 1,
                new OrderEvents.OrderReadyForShipment(orderId, "ORD-X", null));
    }

    private UUID sendCancellation(UUID orderId) {
        return send(orderId, EventTypes.ORDER_CANCELLATION_REQUESTED, 1,
                new OrderEvents.OrderCancellationRequested(orderId, warehouseId, "customer cancelled", "api"));
    }

    /** shipment.events'te bu siparisin event'leri (payload.orderId ile eslesir), yayin sirasiyla. */
    private List<ConsumerRecord<String, String>> shipmentEvents(UUID orderId, int minCount) {
        return KafkaTestSupport.collect(Topics.SHIPMENT_EVENTS, r -> orderId.toString().equals(
                JsonPath.<String>read(r.value(), "$.payload.orderId")), minCount, Duration.ofSeconds(1));
    }

    private static List<String> types(List<ConsumerRecord<String, String>> records) {
        return records.stream().map(r -> (String) JsonPath.read(r.value(), "$.eventType")).toList();
    }

    private Shipment awaitShipment(UUID orderId) {
        await().atMost(Duration.ofSeconds(25)).until(() -> repository.findByOrderId(orderId).isPresent());
        return repository.findByOrderId(orderId).orElseThrow();
    }

    private void awaitProcessed(UUID eventId) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single()).isEqualTo(1));
    }

    private void awaitStatus(UUID orderId, String status) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() ->
                assertThat(repository.findByOrderId(orderId).orElseThrow().getStatus().name()).isEqualTo(status));
    }

    private long dltCount(UUID orderId) {
        return KafkaTestSupport.collect(Topics.ORDER_EVENTS + Topics.DLT_SUFFIX, r -> orderId.toString().equals(r.key()),
                1, Duration.ofMillis(1500)).size();
    }

    // ------------------------------------------------------------------ OrderConfirmed -> sevkiyat

    @Test
    void orderConfirmedPlansTheShipmentAndAnnouncesItWithCausationChain() {
        UUID orderId = UUID.randomUUID();

        UUID eventId = sendConfirmed(orderId, "4");

        List<ConsumerRecord<String, String>> events = shipmentEvents(orderId, 1);
        assertThat(types(events)).containsExactly("ShipmentCreated");
        String json = events.get(0).value();
        Shipment shipment = awaitShipment(orderId);
        assertThat((String) JsonPath.read(json, "$.payload.shipmentId")).isEqualTo(shipment.getId().toString());
        assertThat((String) JsonPath.read(json, "$.payload.shipmentNumber")).isEqualTo(shipment.getShipmentNumber());
        assertThat((String) JsonPath.read(json, "$.payload.warehouseId")).isEqualTo(warehouseId.toString());
        assertThat((String) JsonPath.read(json, "$.correlationId")).isEqualTo("corr-" + orderId);
        assertThat((String) JsonPath.read(json, "$.causationId")).isEqualTo(eventId.toString());
        assertThat(events.get(0).key()).as("partition key = shipmentId").isEqualTo(shipment.getId().toString());
        assertThat(shipment.getStatus().name()).isEqualTo("CREATED");
        assertThat(shipment.getDestinationName()).isEqualTo("Besiktas Magaza");
        assertThat(shipment.getDestinationCity()).isEqualTo("Istanbul");
        assertThat(shipment.getItems()).hasSize(1);
        assertThat(shipment.getItems().get(0).quantity()).isEqualByComparingTo("4");
    }

    @Test
    void capacityExceededBecomesAFailureEventNotADeadLetter() {
        UUID orderId = UUID.randomUUID();

        UUID eventId = sendConfirmed(orderId, "101"); // kapasite 100

        List<ConsumerRecord<String, String>> events = shipmentEvents(orderId, 1);
        assertThat(types(events)).containsExactly("ShipmentCreationFailed");
        String json = events.get(0).value();
        assertThat((String) JsonPath.read(json, "$.payload.reason")).isEqualTo("CAPACITY_EXCEEDED");
        assertThat((String) JsonPath.read(json, "$.payload.detail")).contains("101").contains("100");
        assertThat((String) JsonPath.read(json, "$.causationId")).isEqualTo(eventId.toString());
        assertThat(events.get(0).key()).as("no shipment exists: key = orderId").isEqualTo(orderId.toString());
        awaitProcessed(eventId);
        assertThat(repository.findByOrderId(orderId)).isEmpty();
        assertThat(dltCount(orderId)).isZero();
    }

    @Test
    void exactlyAtCapacityIsStillAccepted() {
        UUID orderId = UUID.randomUUID();

        sendConfirmed(orderId, "100");

        assertThat(types(shipmentEvents(orderId, 1))).containsExactly("ShipmentCreated");
    }

    @Test
    void confirmationWithoutItemsFailsTheShipmentRequest() {
        UUID orderId = UUID.randomUUID();

        send(orderId, EventTypes.ORDER_CONFIRMED, 1, new OrderEvents.OrderConfirmed(orderId, "ORD-OLD", warehouseId,
                null, null, null, null, null)); // eski sozlesme: kalem/teslimat noktasi yok

        List<ConsumerRecord<String, String>> events = shipmentEvents(orderId, 1);
        assertThat((String) JsonPath.read(events.get(0).value(), "$.payload.reason")).isEqualTo("INVALID_REQUEST");
        assertThat(repository.findByOrderId(orderId)).isEmpty();
        assertThat(dltCount(orderId)).isZero();
    }

    @Test
    void redeliveredAndRepeatedConfirmationsCreateExactlyOneShipment() {
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        OrderEvents.OrderConfirmed payload = confirmed(orderId, "4");

        sendWithId(eventId, orderId, EventTypes.ORDER_CONFIRMED, 1, payload);
        sendWithId(eventId, orderId, EventTypes.ORDER_CONFIRMED, 1, payload); // ayni eventId (at-least-once)
        assertThat(types(shipmentEvents(orderId, 1))).containsExactly("ShipmentCreated");

        UUID second = send(orderId, EventTypes.ORDER_CONFIRMED, 1, payload); // farkli eventId, ayni siparis
        awaitProcessed(second);

        assertThat(types(shipmentEvents(orderId, 2))).as("re-announced, never re-created")
                .containsExactly("ShipmentCreated", "ShipmentCreated");
        assertThat(jdbc.sql("SELECT count(*) FROM shipments WHERE order_id = :id").param("id", orderId)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void manyOrdersGetDistinctShipmentNumbers() {
        List<UUID> orders = java.util.stream.IntStream.range(0, 8).mapToObj(i -> UUID.randomUUID()).toList();

        orders.forEach(id -> sendConfirmed(id, "2"));

        List<String> numbers = orders.stream().map(id -> awaitShipment(id).getShipmentNumber()).toList();
        assertThat(numbers).doesNotHaveDuplicates().allMatch(n -> n.matches("SHP-\\d{8}-\\d{6}"));
    }

    // ------------------------------------------------------------------ OrderReadyForShipment

    @Test
    void readyMarksTheShipmentAndIsIgnoredWhenThereIsNothingToMark() {
        UUID early = UUID.randomUUID();
        UUID ignored = sendReady(early); // sevkiyat henuz yok
        awaitProcessed(ignored);
        assertThat(repository.findByOrderId(early)).isEmpty();
        assertThat(dltCount(early)).isZero();

        UUID orderId = UUID.randomUUID();
        sendConfirmed(orderId, "4");
        awaitShipment(orderId);
        sendReady(orderId);
        awaitStatus(orderId, "READY");

        // READY'den sonra gelen ikinci hazir bilgisi zararsiz
        UUID again = sendReady(orderId);
        awaitProcessed(again);
        assertThat(repository.findByOrderId(orderId).orElseThrow().getStatus().name()).isEqualTo("READY");
    }

    // ------------------------------------------------------------------ OrderCancellationRequested

    @Test
    void cancellationRightAfterConfirmationIsProcessedInOrderSoNoShipmentIsLeftBehind() {
        UUID orderId = UUID.randomUUID();

        // ayni key (orderId) -> ayni partition -> once sevkiyat olusur, sonra iptal edilir
        sendConfirmed(orderId, "4");
        sendCancellation(orderId);

        awaitStatus(orderId, "CANCELLED");
        assertThat(types(shipmentEvents(orderId, 2))).containsExactly("ShipmentCreated", "ShipmentCancelled");
        List<ConsumerRecord<String, String>> cancelled = KafkaTestSupport.collect(Topics.SHIPMENT_EVENTS,
                r -> "ShipmentCancelled".equals(JsonPath.<String>read(r.value(), "$.eventType"))
                        && orderId.toString().equals(JsonPath.<String>read(r.value(), "$.payload.orderId")),
                1, Duration.ofMillis(500));
        assertThat((String) JsonPath.read(cancelled.get(0).value(), "$.payload.reason")).isEqualTo("customer cancelled");
    }

    @Test
    void cancellationOfAnOrderWithoutShipmentIsIgnored() {
        UUID orderId = UUID.randomUUID();

        UUID eventId = sendCancellation(orderId);

        awaitProcessed(eventId);
        assertThat(dltCount(orderId)).isZero();
        assertThat(repository.findByOrderId(orderId)).isEmpty();
    }

    @Test
    void repeatedCancellationCancelsOnlyOnce() {
        UUID orderId = UUID.randomUUID();
        sendConfirmed(orderId, "4");
        sendCancellation(orderId);
        awaitStatus(orderId, "CANCELLED");

        UUID again = sendCancellation(orderId);
        awaitProcessed(again);

        assertThat(types(shipmentEvents(orderId, 2))).containsExactly("ShipmentCreated", "ShipmentCancelled");
    }

    // ------------------------------------------------------------------ sevk / teslim event'leri (API -> outbox -> Kafka)

    @Test
    void dispatchAndDeliveryAreAnnouncedInOrderAndALateCancellationChangesNothing() {
        UUID orderId = UUID.randomUUID();
        sendConfirmed(orderId, "4");
        UUID shipmentId = awaitShipment(orderId).getId();
        sendReady(orderId);
        awaitStatus(orderId, "READY");

        shipmentService.dispatch(shipmentId, new DispatchCommand("Carrier A", "34 ABC 123", "Ali", 2), "test");
        UUID late = sendCancellation(orderId); // sevk edilmis sevkiyat iptal edilmez
        awaitProcessed(late);
        assertThat(repository.findById(shipmentId).orElseThrow().getStatus().name()).isEqualTo("DISPATCHED");

        shipmentService.deliver(shipmentId, new DeliverCommand("Store Manager", null), "test");

        List<ConsumerRecord<String, String>> events = shipmentEvents(orderId, 3);
        assertThat(types(events)).containsExactly("ShipmentCreated", "ShipmentDispatched", "ShipmentDelivered");
        assertThat((String) JsonPath.read(events.get(1).value(), "$.payload.carrier")).isEqualTo("Carrier A");
        assertThat((Integer) JsonPath.read(events.get(1).value(), "$.payload.packageCount")).isEqualTo(2);
        assertThat((String) JsonPath.read(events.get(2).value(), "$.payload.receivedBy")).isEqualTo("Store Manager");
    }

    // ------------------------------------------------------------------ sozlesme dayanikliligi

    @Test
    void unsupportedVersionGoesToTheDeadLetterTopicAndUnrelatedTypesAreIgnored() {
        UUID futureOrder = UUID.randomUUID();
        send(futureOrder, EventTypes.ORDER_CONFIRMED, 99, confirmed(futureOrder, "4"));
        UUID createdOrder = UUID.randomUUID();
        UUID ignored = send(createdOrder, EventTypes.ORDER_CREATED, 1, new OrderEvents.OrderCreated(createdOrder,
                "ORD-C", UUID.randomUUID(), warehouseId, List.of()));

        List<ConsumerRecord<String, String>> dead = KafkaTestSupport.collect(Topics.ORDER_EVENTS + Topics.DLT_SUFFIX,
                r -> futureOrder.toString().equals(r.key()), 1, Duration.ofSeconds(1));
        assertThat(dead).hasSize(1);
        assertThat(KafkaTestSupport.header(dead.get(0), "kafka_dlt-exception-message")).contains("Unsupported version 99");
        assertThat(repository.findByOrderId(futureOrder)).isEmpty();
        assertThat(dltCount(createdOrder)).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", ignored)
                .query(Long.class).single()).isZero();
    }
}
