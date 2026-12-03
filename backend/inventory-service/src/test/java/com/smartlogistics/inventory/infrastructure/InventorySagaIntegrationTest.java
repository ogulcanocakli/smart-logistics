package com.smartlogistics.inventory.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.inventory.application.command.AdjustStockCommand;
import com.smartlogistics.inventory.application.service.StockService;
import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.repository.ReferenceDataRepository;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository;
import com.smartlogistics.inventory.domain.repository.StockRepository;
import com.smartlogistics.messaging.EventSerializer;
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
 * Siparis saga'sinin Inventory adimi, gercek Kafka + PostgreSQL uzerinde: OrderCreated -> InventoryReserved /
 * InventoryReservationFailed, OrderCancellationRequested -> InventoryReleased. Is kurali basarisizliklari DLT'ye
 * degil, saga sonucuna (event) donusur.
 */
@SpringBootTest(properties = {
        "messaging.outbox.relay.poll-interval=100ms",
        "messaging.outbox.min-backoff=200ms",
        "messaging.outbox.max-backoff=1s",
        "messaging.consumer.max-retries=2",
        "messaging.consumer.initial-interval=50ms",
        "messaging.consumer.max-interval=200ms",
        "spring.kafka.consumer.group-id=inventory-saga-test"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class InventorySagaIntegrationTest extends AbstractIntegrationTest {

    @Autowired StockService stockService;
    @Autowired StockRepository stockRepository;
    @Autowired StockMovementRepository movementRepository;
    @Autowired ReferenceDataRepository refs;
    @Autowired EventSerializer serializer;
    @Autowired JdbcClient jdbc;

    @AfterAll
    static void closeProducer() {
        KafkaTestSupport.close();
    }

    // ------------------------------------------------------------------ yardimcilar

    private UUID warehouseId;
    private UUID productId;

    @BeforeEach
    void ids() {
        warehouseId = UUID.randomUUID();
        productId = UUID.randomUUID();
    }

    private void stockIn(UUID product, String quantity) {
        stockService.adjust(new AdjustStockCommand(warehouseId, product, MovementType.IN, new BigDecimal(quantity),
                null, null, null));
    }

    private UUID sendOrderCreated(UUID orderId, List<OrderEvents.OrderItem> items) {
        return sendOrderEvent(UUID.randomUUID(), orderId, EventTypes.ORDER_CREATED, 1, "corr-" + orderId,
                new OrderEvents.OrderCreated(orderId, "ORD-TEST", UUID.randomUUID(), warehouseId, items));
    }

    private UUID sendOrderEvent(UUID eventId, UUID orderId, String type, int version, String correlationId,
                                Object payload) {
        KafkaTestSupport.send(Topics.ORDER_EVENTS, orderId.toString(), serializer.serialize(new EventEnvelope<>(
                eventId, type, version, "Order", orderId.toString(), Instant.now(), correlationId, null,
                "test-order-service", payload)));
        return eventId;
    }

    private UUID sendCancellation(UUID orderId) {
        return sendOrderEvent(UUID.randomUUID(), orderId, EventTypes.ORDER_CANCELLATION_REQUESTED, 1, null,
                new OrderEvents.OrderCancellationRequested(orderId, warehouseId, "test", "api"));
    }

    private static OrderEvents.OrderItem item(UUID product, String quantity) {
        return new OrderEvents.OrderItem(product, new BigDecimal(quantity), "PIECE");
    }

    /** inventory.events'te bu siparisin cevaplari, yayin sirasiyla. */
    private List<ConsumerRecord<String, String>> inventoryEvents(UUID orderId, int minCount) {
        return KafkaTestSupport.collect(Topics.INVENTORY_EVENTS, r -> orderId.toString().equals(r.key()), minCount,
                Duration.ofSeconds(1));
    }

    private static List<String> types(List<ConsumerRecord<String, String>> records) {
        return records.stream().map(r -> (String) JsonPath.read(r.value(), "$.eventType")).toList();
    }

    private void awaitProcessed(UUID eventId) {
        await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single()).isEqualTo(1));
    }

    private StockItem stock(UUID product) {
        return stockRepository.find(warehouseId, product).orElseThrow();
    }

    private long reservationRows(UUID orderId, String status) {
        return jdbc.sql("SELECT count(*) FROM stock_reservations WHERE order_id = :id AND status = :s")
                .param("id", orderId).param("s", status).query(Long.class).single();
    }

    private long dltCount(UUID orderId) {
        return KafkaTestSupport.collect(Topics.ORDER_EVENTS + Topics.DLT_SUFFIX,
                r -> orderId.toString().equals(r.key()), 1, Duration.ofMillis(1500)).size();
    }

    private void assertLedgerMatchesBalance(UUID product) {
        StockItem item = stock(product);
        StockMovementRepository.LedgerTotals totals = movementRepository.totals(warehouseId, product);
        assertThat(totals.onHand()).isEqualByComparingTo(item.onHandQuantity());
        assertThat(totals.reserved()).isEqualByComparingTo(item.reservedQuantity());
    }

    // ------------------------------------------------------------------ OrderCreated -> rezervasyon

    @Test
    void orderCreatedReservesStockAndAnnouncesItWithCausationChain() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();

        UUID eventId = sendOrderCreated(orderId, List.of(item(productId, "4")));

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 1);
        assertThat(types(events)).containsExactly("InventoryReserved");
        String json = events.get(0).value();
        assertThat((String) JsonPath.read(json, "$.payload.orderId")).isEqualTo(orderId.toString());
        assertThat((String) JsonPath.read(json, "$.payload.warehouseId")).isEqualTo(warehouseId.toString());
        assertThat(((Number) JsonPath.read(json, "$.payload.items[0].quantity")).doubleValue()).isEqualTo(4.0);
        // izlenebilirlik: ayni correlationId, tetikleyen event causationId
        assertThat((String) JsonPath.read(json, "$.correlationId")).isEqualTo("corr-" + orderId);
        assertThat((String) JsonPath.read(json, "$.causationId")).isEqualTo(eventId.toString());
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("4");
        assertThat(stock(productId).availableQuantity()).isEqualByComparingTo("6");
        assertThat(reservationRows(orderId, "ACTIVE")).isEqualTo(1);
        assertLedgerMatchesBalance(productId);
    }

    @Test
    void insufficientStockBecomesAFailureEventNotADeadLetter() {
        stockIn(productId, "3");
        UUID orderId = UUID.randomUUID();
        UUID eventId = sendOrderCreated(orderId, List.of(item(productId, "5")));

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 1);

        assertThat(types(events)).containsExactly("InventoryReservationFailed");
        String json = events.get(0).value();
        assertThat((String) JsonPath.read(json, "$.payload.reason")).isEqualTo("INSUFFICIENT_STOCK");
        assertThat((String) JsonPath.read(json, "$.payload.productId")).isEqualTo(productId.toString());
        assertThat(((Number) JsonPath.read(json, "$.payload.requested")).doubleValue()).isEqualTo(5.0);
        assertThat(((Number) JsonPath.read(json, "$.payload.available")).doubleValue()).isEqualTo(3.0);
        assertThat((String) JsonPath.read(json, "$.causationId")).isEqualTo(eventId.toString());
        // OrderCreated basariyla islendi (offset ilerledi, inbox kaydi var); DLT'ye gitmedi; stok degismedi
        awaitProcessed(eventId);
        assertThat(dltCount(orderId)).isZero();
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("0");
        assertThat(reservationRows(orderId, "ACTIVE")).isZero();
    }

    @Test
    void multiItemShortageRollsBackTheWholeReservation() {
        UUID plentiful = UUID.randomUUID();
        UUID scarce = UUID.randomUUID();
        stockIn(plentiful, "10");
        stockIn(scarce, "1");
        UUID orderId = UUID.randomUUID();

        sendOrderCreated(orderId, List.of(item(plentiful, "3"), item(scarce, "2")));

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 1);
        assertThat(types(events)).containsExactly("InventoryReservationFailed");
        // urunler UUID sirasiyla islenir; hangisinde patlarsa patlasin hicbir rezervasyon kalmaz (savepoint)
        assertThat(reservationRows(orderId, "ACTIVE")).isZero();
        assertThat(stock(plentiful).reservedQuantity()).isEqualByComparingTo("0");
        assertThat(stock(scarce).reservedQuantity()).isEqualByComparingTo("0");
        assertLedgerMatchesBalance(plentiful);
        assertLedgerMatchesBalance(scarce);
    }

    @Test
    void unavailableWarehouseOrInactiveProductFailTheReservation() {
        stockIn(productId, "10");
        UUID maintenanceOrder = UUID.randomUUID();
        refs.upsertWarehouse(warehouseId, "WH-M", "Maintenance DC", "MAINTENANCE", Instant.now(), Instant.now());
        sendOrderCreated(maintenanceOrder, List.of(item(productId, "1")));
        List<ConsumerRecord<String, String>> first = inventoryEvents(maintenanceOrder, 1);
        assertThat((String) JsonPath.read(first.get(0).value(), "$.payload.reason"))
                .isEqualTo("WAREHOUSE_NOT_OPERATIONAL");

        // depo tekrar aktif, ama urun pasif
        refs.upsertWarehouse(warehouseId, "WH-M", "Maintenance DC", "ACTIVE", Instant.now().plusSeconds(1), Instant.now());
        refs.upsertProduct(productId, "SKU-X", "Inactive", false, Instant.now(), Instant.now());
        UUID inactiveOrder = UUID.randomUUID();
        sendOrderCreated(inactiveOrder, List.of(item(productId, "1")));
        List<ConsumerRecord<String, String>> second = inventoryEvents(inactiveOrder, 1);
        assertThat((String) JsonPath.read(second.get(0).value(), "$.payload.reason")).isEqualTo("PRODUCT_INACTIVE");
        assertThat((String) JsonPath.read(second.get(0).value(), "$.payload.productId")).isEqualTo(productId.toString());

        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("0");
    }

    @Test
    void unknownProductAndWarehouseAreNotBlockedByTheReferenceModel() {
        // referans modeli yalnizca BILINEN kayitlar icin karar verir (eventual consistency: yeni kayit henuz gelmemis olabilir)
        stockIn(productId, "5");
        UUID orderId = UUID.randomUUID();

        sendOrderCreated(orderId, List.of(item(productId, "2")));

        assertThat(types(inventoryEvents(orderId, 1))).containsExactly("InventoryReserved");
    }

    @Test
    void invalidOrderRequestFailsTheSagaInsteadOfDeadLettering() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();

        sendOrderCreated(orderId, List.of(item(productId, "1"), item(productId, "2"))); // ayni urun iki kez

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 1);
        assertThat((String) JsonPath.read(events.get(0).value(), "$.payload.reason")).isEqualTo("INVALID_ORDER");
        assertThat(dltCount(orderId)).isZero();
    }

    @Test
    void redeliveredOrderCreatedReservesOnlyOnce() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        OrderEvents.OrderCreated payload = new OrderEvents.OrderCreated(orderId, "ORD-T", UUID.randomUUID(),
                warehouseId, List.of(item(productId, "4")));

        sendOrderEvent(eventId, orderId, EventTypes.ORDER_CREATED, 1, null, payload);
        sendOrderEvent(eventId, orderId, EventTypes.ORDER_CREATED, 1, null, payload); // ayni eventId (at-least-once)
        UUID sentinel = sendCancellation(UUID.randomUUID()); // ayni partition garanti degil; yine de isle
        awaitProcessed(sentinel);

        assertThat(types(inventoryEvents(orderId, 1))).containsExactly("InventoryReserved");
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("4");
        assertThat(reservationRows(orderId, "ACTIVE")).isEqualTo(1);
    }

    @Test
    void secondOrderCreatedForAnAlreadyReservedOrderReannouncesWithoutReservingTwice() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();
        sendOrderCreated(orderId, List.of(item(productId, "4")));
        assertThat(types(inventoryEvents(orderId, 1))).containsExactly("InventoryReserved");

        // farkli eventId ile ayni siparis tekrar geldi (ornegin uretici yeniden yayinladi)
        UUID second = sendOrderCreated(orderId, List.of(item(productId, "4")));
        awaitProcessed(second);

        assertThat(types(inventoryEvents(orderId, 2))).containsExactly("InventoryReserved", "InventoryReserved");
        assertThat(stock(productId).reservedQuantity()).as("stock must not be reserved twice").isEqualByComparingTo("4");
        assertThat(reservationRows(orderId, "ACTIVE")).isEqualTo(1);
        assertLedgerMatchesBalance(productId);
    }

    @Test
    void lastUnitGoesToExactlyOneOrder() {
        stockIn(productId, "1");
        List<UUID> orders = java.util.stream.IntStream.range(0, 6).mapToObj(i -> UUID.randomUUID()).toList();

        orders.forEach(id -> sendOrderCreated(id, List.of(item(productId, "1"))));

        long reserved = 0;
        long failed = 0;
        for (UUID id : orders) {
            List<String> t = types(inventoryEvents(id, 1));
            reserved += t.stream().filter("InventoryReserved"::equals).count();
            failed += t.stream().filter("InventoryReservationFailed"::equals).count();
        }
        assertThat(reserved).isEqualTo(1);
        assertThat(failed).isEqualTo(5);
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("1");
        assertLedgerMatchesBalance(productId);
    }

    // ------------------------------------------------------------------ OrderCancellationRequested -> compensation

    @Test
    void cancellationReleasesReservedStockAndAcknowledges() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();
        sendOrderCreated(orderId, List.of(item(productId, "4")));
        assertThat(types(inventoryEvents(orderId, 1))).containsExactly("InventoryReserved");

        UUID cancel = sendCancellation(orderId);

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 2);
        assertThat(types(events)).containsExactly("InventoryReserved", "InventoryReleased");
        String released = events.get(1).value();
        assertThat((String) JsonPath.read(released, "$.payload.warehouseId")).isEqualTo(warehouseId.toString());
        assertThat(((Number) JsonPath.read(released, "$.payload.items[0].quantity")).doubleValue()).isEqualTo(4.0);
        assertThat((String) JsonPath.read(released, "$.causationId")).isEqualTo(cancel.toString());
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("0");
        assertThat(stock(productId).availableQuantity()).isEqualByComparingTo("10");
        assertThat(reservationRows(orderId, "RELEASED")).isEqualTo(1);
        assertLedgerMatchesBalance(productId);
    }

    @Test
    void cancellationOfAnOrderWithoutReservationsStillAcknowledgesSoTheSagaCanFinish() {
        UUID orderId = UUID.randomUUID(); // hic rezervasyon yok

        sendCancellation(orderId);

        List<ConsumerRecord<String, String>> events = inventoryEvents(orderId, 1);
        assertThat(types(events)).containsExactly("InventoryReleased");
        assertThat((Object) JsonPath.read(events.get(0).value(), "$.payload.warehouseId")).isNull();
        assertThat((List<?>) JsonPath.read(events.get(0).value(), "$.payload.items")).isEmpty();
    }

    @Test
    void repeatedCancellationNeverReleasesTwice() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();
        sendOrderCreated(orderId, List.of(item(productId, "4")));
        inventoryEvents(orderId, 1);
        sendCancellation(orderId);
        inventoryEvents(orderId, 2);

        UUID again = sendCancellation(orderId); // yeni eventId: inbox elemez; is mantigi idempotent olmali
        awaitProcessed(again);

        assertThat(types(inventoryEvents(orderId, 3))).containsExactly("InventoryReserved", "InventoryReleased",
                "InventoryReleased");
        assertThat(stock(productId).reservedQuantity()).as("must not go negative or double-release")
                .isEqualByComparingTo("0");
        assertThat(movementRepository.totals(warehouseId, productId).reserved()).isEqualByComparingTo("0");
        assertLedgerMatchesBalance(productId);
    }

    @Test
    void cancellationRightAfterCreationIsProcessedInOrderSoStockIsNeverLeaked() {
        stockIn(productId, "10");
        UUID orderId = UUID.randomUUID();

        // ayni key (orderId) -> ayni partition -> OrderCreated, iptalden once islenir
        sendOrderCreated(orderId, List.of(item(productId, "4")));
        sendCancellation(orderId);

        assertThat(types(inventoryEvents(orderId, 2))).containsExactly("InventoryReserved", "InventoryReleased");
        assertThat(stock(productId).reservedQuantity()).isEqualByComparingTo("0");
        assertThat(stock(productId).availableQuantity()).isEqualByComparingTo("10");
    }

    // ------------------------------------------------------------------ sozlesme dayanikliligi

    @Test
    void unsupportedVersionGoesToTheDeadLetterTopicAndUnknownTypesAreIgnored() {
        stockIn(productId, "10");
        UUID futureOrder = UUID.randomUUID();
        sendOrderEvent(UUID.randomUUID(), futureOrder, EventTypes.ORDER_CREATED, 99, null,
                new OrderEvents.OrderCreated(futureOrder, "ORD-F", UUID.randomUUID(), warehouseId,
                        List.of(item(productId, "1"))));
        UUID confirmedOrder = UUID.randomUUID();
        UUID ignored = sendOrderEvent(UUID.randomUUID(), confirmedOrder, EventTypes.ORDER_CONFIRMED, 1, null,
                new OrderEvents.OrderConfirmed(confirmedOrder, "ORD-C", warehouseId, null, null, null,
                        null, null));

        List<ConsumerRecord<String, String>> dead = KafkaTestSupport.collect(Topics.ORDER_EVENTS + Topics.DLT_SUFFIX,
                r -> futureOrder.toString().equals(r.key()), 1, Duration.ofSeconds(1));
        assertThat(dead).hasSize(1);
        assertThat(KafkaTestSupport.header(dead.get(0), "kafka_dlt-exception-message")).contains("Unsupported version 99");
        assertThat(reservationRows(futureOrder, "ACTIVE")).isZero();
        assertThat(dltCount(confirmedOrder)).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", ignored)
                .query(Long.class).single()).isZero();
    }
}
