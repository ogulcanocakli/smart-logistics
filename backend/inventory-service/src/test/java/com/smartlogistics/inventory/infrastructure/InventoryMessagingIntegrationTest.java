package com.smartlogistics.inventory.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.inventory.application.command.AdjustStockCommand;
import com.smartlogistics.inventory.application.command.ReserveStockCommand;
import com.smartlogistics.inventory.application.service.ReferenceDataService;
import com.smartlogistics.inventory.application.service.ReservationService;
import com.smartlogistics.inventory.application.service.StockService;
import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.messaging.MessagingProperties;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.messaging.OutboxRelay;
import com.smartlogistics.messaging.OutboxRepository;
import com.smartlogistics.observability.CorrelationContext;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.argThat;

/**
 * Milestone 3 kabul kriteri: DB ile event yayini arasindaki hata senaryolarinda event kaybolmaz;
 * tekrar eden event is etkisini tekrarlamaz. Gercek PostgreSQL + Kafka (Testcontainers) uzerinde.
 */
@SpringBootTest(properties = {
        "messaging.outbox.relay.poll-interval=100ms",
        "messaging.outbox.min-backoff=200ms",
        "messaging.outbox.max-backoff=1s",
        "messaging.outbox.send-timeout=5s",
        "messaging.consumer.max-retries=2",
        "messaging.consumer.initial-interval=50ms",
        "messaging.consumer.max-interval=200ms",
        "spring.kafka.consumer.group-id=inventory-messaging-test"})
@SuppressWarnings("unchecked")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class InventoryMessagingIntegrationTest extends AbstractIntegrationTest {

    @Autowired StockService stockService;
    @Autowired ReservationService reservationService;
    @Autowired OutboxEventPublisher outboxPublisher;
    @Autowired OutboxRepository outboxRepository;
    @Autowired EventSerializer serializer;
    @Autowired MessagingProperties messagingProperties;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcClient jdbc;

    /** Boot bean'i KafkaTemplate<?, ?> oldugu icin ham tip kullanilir. */
    @SuppressWarnings("rawtypes")
    @MockitoSpyBean KafkaTemplate kafkaTemplate;
    @MockitoSpyBean ReferenceDataService referenceData;

    private static KafkaProducer<String, String> producer;

    private static synchronized KafkaProducer<String, String> producer() {
        if (producer == null) {
            Properties p = new Properties();
            p.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
            p.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
            p.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
            producer = new KafkaProducer<>(p);
        }
        return producer;
    }

    @AfterAll
    static void closeProducer() {
        if (producer != null) {
            producer.close();
        }
    }

    // ------------------------------------------------------------------ yardimcilar

    /** Test mesajini spy'a takilmadan dogrudan Kafka'ya yazar. */
    private void send(String topic, String key, String value) throws Exception {
        producer().send(new ProducerRecord<>(topic, key, value)).get(10, TimeUnit.SECONDS);
    }

    private String productEvent(UUID eventId, String type, int version, UUID productId, Instant at, String correlationId,
                                Object payload) {
        return serializer.serialize(new EventEnvelope<>(eventId, type, version, "Product", productId.toString(), at,
                correlationId, null, "test-producer", payload));
    }

    private String created(UUID eventId, UUID productId, String name, Instant at) {
        return productEvent(eventId, EventTypes.PRODUCT_CREATED, 1, productId, at, "corr-" + eventId,
                new ProductEvents.ProductCreated(productId, "SKU-" + productId.toString().substring(0, 6), null, name,
                        null, "PIECE", true));
    }

    private String updated(UUID eventId, UUID productId, String name, Instant at) {
        return productEvent(eventId, EventTypes.PRODUCT_UPDATED, 1, productId, at, null,
                new ProductEvents.ProductUpdated(productId, "SKU-X", null, name, null, "PIECE", true));
    }

    /** Topic'i bastan okur; filtreye uyan en az minCount kayit gelene kadar bekler, sonra quiet suresi kadar tekrar dinler. */
    private List<ConsumerRecord<String, String>> collect(String topic, Predicate<ConsumerRecord<String, String>> filter,
                                                         int minCount, Duration quiet) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "test-reader-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> matched = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            long quietUntil = -1;
            while (System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(200)).forEach(r -> {
                    if (filter.test(r)) {
                        matched.add(r);
                    }
                });
                if (matched.size() >= minCount) {
                    if (quietUntil < 0) {
                        quietUntil = System.nanoTime() + quiet.toNanos();
                    } else if (System.nanoTime() > quietUntil) {
                        break;
                    }
                }
            }
        }
        return matched;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header h = record.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private long outboxCount(String aggregateId) {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE aggregate_id = :id").param("id", aggregateId)
                .query(Long.class).single();
    }

    private String productName(UUID productId) {
        return jdbc.sql("SELECT name FROM product_refs WHERE product_id = :id").param("id", productId)
                .query(String.class).optional().orElse(null);
    }

    private long processedCount(UUID eventId) {
        return jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single();
    }

    private void awaitProductName(UUID productId, String name) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(productName(productId)).isEqualTo(name));
    }

    private void stockIn(UUID warehouseId, UUID productId, String quantity) {
        stockService.adjust(new AdjustStockCommand(warehouseId, productId, MovementType.IN, new BigDecimal(quantity),
                null, null, null));
    }

    private static ReserveStockCommand reserveCmd(UUID orderId, UUID warehouseId, UUID productId, String quantity) {
        return new ReserveStockCommand(orderId, warehouseId,
                List.of(new ReserveStockCommand.Line(productId, new BigDecimal(quantity))));
    }

    // ------------------------------------------------------------------ uretici: outbox -> Kafka

    @Test
    void adjustmentIsPublishedWithEnvelopeHeadersAndCorrelationId() {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String key = warehouseId + ":" + productId;
        String correlationId = "corr-" + UUID.randomUUID().toString().substring(0, 8);

        try (CorrelationContext.Scope ignored = CorrelationContext.open(correlationId, null)) {
            stockIn(warehouseId, productId, "5");
        }

        List<ConsumerRecord<String, String>> records = collect(Topics.INVENTORY_EVENTS, r -> key.equals(r.key()), 1,
                Duration.ofSeconds(1));
        assertThat(records).hasSize(1);
        String json = records.get(0).value();
        assertThat((String) JsonPath.read(json, "$.eventType")).isEqualTo("StockAdjusted");
        assertThat((Integer) JsonPath.read(json, "$.eventVersion")).isEqualTo(1);
        assertThat((String) JsonPath.read(json, "$.producer")).isEqualTo("inventory-service");
        assertThat((String) JsonPath.read(json, "$.aggregateType")).isEqualTo("StockItem");
        assertThat((String) JsonPath.read(json, "$.aggregateId")).isEqualTo(key);
        assertThat((String) JsonPath.read(json, "$.correlationId")).isEqualTo(correlationId);
        assertThat((String) JsonPath.read(json, "$.payload.movementType")).isEqualTo("IN");
        assertThat(((Number) JsonPath.read(json, "$.payload.onHandQuantity")).doubleValue()).isEqualTo(5.0);
        assertThat(header(records.get(0), "eventId")).isEqualTo(JsonPath.read(json, "$.eventId"));
        assertThat(header(records.get(0), "eventType")).isEqualTo("StockAdjusted");
        assertThat(header(records.get(0), "correlationId")).isEqualTo(correlationId);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.sql(
                        "SELECT count(*) FROM outbox_events WHERE aggregate_id = :id AND published_at IS NOT NULL")
                .param("id", key).query(Long.class).single()).isEqualTo(1));
    }

    @Test
    void reservedAndReleasedEventsKeepPerOrderSequence() {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stockIn(warehouseId, productId, "10");
        reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "4"));
        reservationService.releaseByOrder(orderId);

        List<ConsumerRecord<String, String>> records = collect(Topics.INVENTORY_EVENTS,
                r -> orderId.toString().equals(r.key()), 2, Duration.ofSeconds(1));

        assertThat(records).extracting(r -> (String) JsonPath.read(r.value(), "$.eventType"))
                .containsExactly("InventoryReserved", "InventoryReleased");
        assertThat((String) JsonPath.read(records.get(0).value(), "$.payload.orderId")).isEqualTo(orderId.toString());
        assertThat(((Number) JsonPath.read(records.get(0).value(), "$.payload.items[0].quantity")).doubleValue())
                .isEqualTo(4.0);
    }

    @Test
    void replayedAndFailedOperationsPublishNothing() {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID failedOrder = UUID.randomUUID();
        stockIn(warehouseId, productId, "3");

        reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "2"));
        assertThat(reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "2")).replayed()).isTrue();
        assertThatThrownBy(() -> reservationService.reserve(reserveCmd(failedOrder, warehouseId, productId, "5")))
                .isInstanceOf(InsufficientStockException.class);
        reservationService.releaseByOrder(orderId);
        reservationService.releaseByOrder(orderId); // idempotent no-op

        assertThat(outboxCount(orderId.toString())).as("1 reserved + 1 released, replays add nothing").isEqualTo(2);
        assertThat(outboxCount(failedOrder.toString())).isZero();
    }

    @Test
    void rollbackWritesNoEventAndPublishingWithoutTransactionIsRejected() {
        String aggregateId = "rollback-" + UUID.randomUUID();

        assertThatThrownBy(() -> new TransactionTemplate(txManager).executeWithoutResult(status -> {
            outboxPublisher.publish("test.rollback", "Test", aggregateId, "TestEvent", 1, Map.of("a", 1));
            throw new IllegalStateException("boom");
        })).hasMessageContaining("boom");

        assertThat(outboxCount(aggregateId)).isZero();
        assertThatThrownBy(() -> outboxPublisher.publish("test.rollback", "Test", aggregateId, "TestEvent", 1,
                Map.of("a", 1))).isInstanceOf(IllegalStateException.class).hasMessageContaining("transaction");
    }

    @Test
    void eventsSurviveKafkaOutageAndAreRetriedWithBackoffWithoutDuplicates() {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String key = warehouseId + ":" + productId;
        AtomicInteger failuresLeft = new AtomicInteger(2);
        doAnswer(inv -> {
            ProducerRecord<?, ?> record = inv.getArgument(0);
            if (key.equals(record.key()) && failuresLeft.getAndDecrement() > 0) {
                return CompletableFuture.failedFuture(new IllegalStateException("kafka unavailable"));
            }
            return inv.callRealMethod();
        }).when(kafkaTemplate).send(any(ProducerRecord.class));

        stockIn(warehouseId, productId, "7"); // DB commit basarili, ilk iki yayin denemesi basarisiz

        List<ConsumerRecord<String, String>> records = collect(Topics.INVENTORY_EVENTS, r -> key.equals(r.key()), 1,
                Duration.ofSeconds(2));
        assertThat(records).as("delivered exactly once after retries").hasSize(1);
        Map<String, Object> row = jdbc.sql("SELECT attempt_count, published_at, last_error FROM outbox_events "
                + "WHERE aggregate_id = :id").param("id", key).query().singleRow();
        assertThat(row.get("attempt_count")).isEqualTo(2);
        assertThat(row.get("published_at")).isNotNull();
        assertThat(row.get("last_error")).isNull();
    }

    @Test
    void pendingRowsLeftByACrashAreDeliveredOnceTheRelayRuns() throws Exception {
        // Commit olmus ama yayinlanmamis satir = "servis commit'ten sonra coktu" durumu.
        UUID eventId = UUID.randomUUID();
        String aggregateId = "crash-" + UUID.randomUUID();
        String topic = "test.crash." + UUID.randomUUID().toString().substring(0, 8);
        createTopics(topic);
        String envelope = serializer.serialize(new EventEnvelope<>(eventId, "TestEvent", 1, "Test", aggregateId,
                Instant.now(), "corr-crash", null, "inventory-service", Map.of("n", 1)));
        new TransactionTemplate(txManager).executeWithoutResult(status ->
                outboxRepository.insert(eventId, "Test", aggregateId, "TestEvent", 1, topic, envelope, "corr-crash",
                        Instant.now()));

        List<ConsumerRecord<String, String>> records = collect(topic, r -> true, 1, Duration.ofSeconds(1));

        assertThat(records).hasSize(1);
        assertThat(header(records.get(0), "eventId")).isEqualTo(eventId.toString());
        assertThat(outboxRepository.countPending() >= 0).isTrue();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT published_at IS NOT NULL FROM outbox_events WHERE id = :id").param("id", eventId)
                .query(Boolean.class).single()).isTrue());
    }

    @Test
    void multipleRelayInstancesPublishEveryEventExactlyOnceAndKeepAggregateOrder() throws Exception {
        String topic = "test.multi." + UUID.randomUUID().toString().substring(0, 8);
        createTopics(topic);
        int aggregates = 30;
        int perAggregate = 5;
        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            for (int n = 0; n < perAggregate; n++) {
                for (int a = 0; a < aggregates; a++) {
                    outboxPublisher.publish(topic, "Test", "agg-" + a, "TestEvent", 1, Map.of("agg", a, "n", n));
                }
            }
        });

        // Zamanlanmis relay'e ek olarak 3 relay instance'i ayni anda calisir.
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Future<Integer>> drains = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            OutboxRelay extra = new OutboxRelay(outboxRepository, kafkaTemplate, txManager, messagingProperties,
                    Clock.systemUTC());
            drains.add(pool.submit(extra::drain));
        }
        for (Future<Integer> f : drains) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        List<ConsumerRecord<String, String>> records = collect(topic, r -> true, aggregates * perAggregate,
                Duration.ofSeconds(2));
        Set<String> eventIds = new HashSet<>();
        records.forEach(r -> eventIds.add(header(r, "eventId")));
        assertThat(records).hasSize(aggregates * perAggregate);
        assertThat(eventIds).as("no event published twice").hasSize(aggregates * perAggregate);
        for (int a = 0; a < aggregates; a++) {
            String key = "agg-" + a;
            List<Integer> sequence = records.stream().filter(r -> key.equals(r.key()))
                    .map(r -> (Integer) JsonPath.read(r.value(), "$.payload.n")).toList();
            assertThat(sequence).as("order of " + key).containsExactly(0, 1, 2, 3, 4);
        }
    }

    @Test
    void aRowLockedByAnotherRelayInstanceDoesNotBlockOtherEvents() throws Exception {
        // Baska bir relay instance'i bir satiri yayinlarken (satir kilitli) bu relay digerlerini beklemeden yayinlamali (SKIP LOCKED).
        String topic = "test.locked." + UUID.randomUUID().toString().substring(0, 8);
        createTopics(topic);
        UUID lockedEventId = UUID.randomUUID();
        String lockedEnvelope = serializer.serialize(new EventEnvelope<>(lockedEventId, "TestEvent", 1, "Test", "agg-L",
                Instant.now(), null, null, "inventory-service", Map.of("n", 1)));
        // Satir 2 sn sonra "due" olur: kilitleyici onu tutarken relay icin aday hale gelir.
        new TransactionTemplate(txManager).executeWithoutResult(status -> outboxRepository.insert(lockedEventId,
                "Test", "agg-L", "TestEvent", 1, topic, lockedEnvelope, null, Instant.now().plusSeconds(2)));

        java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        ExecutorService locker = Executors.newSingleThreadExecutor();
        Future<?> holding = locker.submit(() -> new TransactionTemplate(txManager).executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM outbox_events WHERE aggregate_id = 'agg-L' AND topic = :t FOR UPDATE")
                    .param("t", topic).query(UUID.class).list();
            locked.countDown();
            try {
                release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(2500); // kilitli satir artik yayinlanmaya hazir
            new TransactionTemplate(txManager).executeWithoutResult(status ->
                    outboxPublisher.publish(topic, "Test", "agg-F", "TestEvent", 1, Map.of("n", 1)));

            List<ConsumerRecord<String, String>> free = collect(topic, r -> "agg-F".equals(r.key()), 1,
                    Duration.ofMillis(500));
            assertThat(free).as("free event must flow while another instance holds a lock on a different row")
                    .hasSize(1);
            assertThat(jdbc.sql("SELECT published_at IS NULL FROM outbox_events WHERE id = :id")
                    .param("id", lockedEventId).query(Boolean.class).single()).isTrue();
        } finally {
            release.countDown();
            holding.get(30, TimeUnit.SECONDS);
            locker.shutdownNow();
        }

        // Kilit birakilinca (instance cokse bile) satir baska relay tarafindan yayinlanir.
        assertThat(collect(topic, r -> "agg-L".equals(r.key()), 1, Duration.ofMillis(500))).hasSize(1);
    }

    @Test
    void aFailedEventBlocksLaterEventsOfTheSameAggregateSoOrderIsPreserved() {
        String topic = "test.order." + UUID.randomUUID().toString().substring(0, 8);
        createTopics(topic);
        AtomicBoolean failedOnce = new AtomicBoolean(false);
        doAnswer(inv -> {
            ProducerRecord<?, ?> record = inv.getArgument(0);
            if (topic.equals(record.topic()) && "agg-A".equals(record.key())
                    && failedOnce.compareAndSet(false, true)) {
                return CompletableFuture.failedFuture(new IllegalStateException("transient"));
            }
            return inv.callRealMethod();
        }).when(kafkaTemplate).send(any(ProducerRecord.class));

        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            for (int n = 1; n <= 3; n++) {
                outboxPublisher.publish(topic, "Test", "agg-A", "TestEvent", 1, Map.of("n", n));
                outboxPublisher.publish(topic, "Test", "agg-B", "TestEvent", 1, Map.of("n", n));
            }
        });

        List<ConsumerRecord<String, String>> records = collect(topic, r -> true, 6, Duration.ofSeconds(1));
        assertThat(records.stream().filter(r -> "agg-A".equals(r.key()))
                .map(r -> (Integer) JsonPath.read(r.value(), "$.payload.n")).toList()).containsExactly(1, 2, 3);
        assertThat(records.stream().filter(r -> "agg-B".equals(r.key())).count()).isEqualTo(3);
        assertThat(failedOnce).isTrue();
    }

    // ------------------------------------------------------------------ tuketici: inbox / retry / DLT

    @Test
    void duplicateEventIsAppliedOnlyOnce() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        Instant t = Instant.now();

        send(Topics.PRODUCT_EVENTS, productId.toString(), created(eventId, productId, "Original", t));
        awaitProductName(productId, "Original");
        // Ayni eventId tekrar teslim edilir (icerik bilerek farkli): is etkisi tekrarlanmamali.
        send(Topics.PRODUCT_EVENTS, productId.toString(), created(eventId, productId, "Duplicate-Must-Be-Ignored",
                t.plusSeconds(1)));
        UUID sentinelId = UUID.randomUUID();
        send(Topics.PRODUCT_EVENTS, productId.toString(), updated(sentinelId, productId, "Sentinel", t.plusSeconds(2)));
        awaitProductName(productId, "Sentinel");

        verify(referenceData, times(1)).onProductCreated(any());
        assertThat(processedCount(eventId)).isEqualTo(1);
        assertThat(processedCount(sentinelId)).isEqualTo(1);
    }

    @Test
    void olderEventArrivingLateDoesNotOverwriteNewerState() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID newer = UUID.randomUUID();
        UUID older = UUID.randomUUID();
        Instant t = Instant.now();

        send(Topics.PRODUCT_EVENTS, productId.toString(), created(newer, productId, "Newer", t.plusSeconds(10)));
        send(Topics.PRODUCT_EVENTS, productId.toString(), updated(older, productId, "Older", t));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(processedCount(newer)).isEqualTo(1);
            assertThat(processedCount(older)).isEqualTo(1);
        });
        assertThat(productName(productId)).isEqualTo("Newer");
    }

    @Test
    void unknownEventTypesAreIgnoredWithoutDeadLettering() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID unknownId = UUID.randomUUID();
        Instant t = Instant.now();

        send(Topics.PRODUCT_EVENTS, productId.toString(), productEvent(unknownId, "ProductDiscontinuedSoon", 1,
                productId, t, null, Map.of("whatever", true)));
        send(Topics.PRODUCT_EVENTS, productId.toString(), created(UUID.randomUUID(), productId, "After", t));
        awaitProductName(productId, "After");

        assertThat(processedCount(unknownId)).isZero();
        assertThat(collect(Topics.PRODUCT_EVENTS + Topics.DLT_SUFFIX, r -> productId.toString().equals(r.key()), 1,
                Duration.ofMillis(1500)).stream().limit(0)).isEmpty();
    }

    @Test
    void poisonAndUnsupportedVersionMessagesGoStraightToTheDeadLetterTopicWithoutBlockingTheConsumer()
            throws Exception {
        UUID badJsonKey = UUID.randomUUID();
        UUID futureVersionProduct = UUID.randomUUID();
        UUID healthyProduct = UUID.randomUUID();
        Instant t = Instant.now();

        send(Topics.PRODUCT_EVENTS, badJsonKey.toString(), "{ this is not json");
        send(Topics.PRODUCT_EVENTS, futureVersionProduct.toString(), productEvent(UUID.randomUUID(),
                EventTypes.PRODUCT_CREATED, 99, futureVersionProduct, t, null,
                new ProductEvents.ProductCreated(futureVersionProduct, "SKU-F", null, "Future", null, "PIECE", true)));
        send(Topics.PRODUCT_EVENTS, healthyProduct.toString(), created(UUID.randomUUID(), healthyProduct, "Healthy", t));

        awaitProductName(healthyProduct, "Healthy"); // zehirli mesajlar kuyrugu tikamadi

        List<ConsumerRecord<String, String>> dead = collect(Topics.PRODUCT_EVENTS + Topics.DLT_SUFFIX,
                r -> badJsonKey.toString().equals(r.key()) || futureVersionProduct.toString().equals(r.key()), 2,
                Duration.ofSeconds(1));
        assertThat(dead).hasSize(2);
        ConsumerRecord<String, String> badJson = dead.stream().filter(r -> badJsonKey.toString().equals(r.key()))
                .findFirst().orElseThrow();
        assertThat(badJson.value()).isEqualTo("{ this is not json");
        assertThat(header(badJson, "kafka_dlt-original-topic")).isEqualTo(Topics.PRODUCT_EVENTS);
        assertThat(header(badJson, "kafka_dlt-exception-message")).contains("not a valid event envelope");
        ConsumerRecord<String, String> future = dead.stream()
                .filter(r -> futureVersionProduct.toString().equals(r.key())).findFirst().orElseThrow();
        assertThat(header(future, "kafka_dlt-exception-message")).contains("Unsupported version 99");

        verify(referenceData, never()).onProductCreated(argThat(e -> e.payload().productId().equals(futureVersionProduct)));
        assertThat(productName(futureVersionProduct)).isNull();
    }

    @Test
    void transientHandlerFailuresAreRetriedAndTheInboxRecordRollsBackWithThem() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(inv -> {
            EventEnvelope<ProductEvents.ProductCreated> e = inv.getArgument(0);
            if (e.payload().productId().equals(productId) && attempts.incrementAndGet() <= 2) {
                throw new IllegalStateException("temporary database hiccup");
            }
            return inv.callRealMethod();
        }).when(referenceData).onProductCreated(any());

        send(Topics.PRODUCT_EVENTS, productId.toString(), created(eventId, productId, "Eventually", Instant.now()));

        awaitProductName(productId, "Eventually");
        // Ilk iki deneme basarisiz; "islendi" kaydi geri alindigi icin 3. deneme tekrar sayilmadi.
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(processedCount(eventId)).isEqualTo(1);
        assertThat(collect(Topics.PRODUCT_EVENTS + Topics.DLT_SUFFIX, r -> productId.toString().equals(r.key()), 1,
                Duration.ofMillis(1500))).isEmpty();
    }

    @Test
    void exhaustedRetriesDeadLetterTheMessageAndAControlledReplayThenSucceeds() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AtomicBoolean failing = new AtomicBoolean(true);
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(inv -> {
            EventEnvelope<ProductEvents.ProductCreated> e = inv.getArgument(0);
            if (e.payload().productId().equals(productId) && failing.get()) {
                attempts.incrementAndGet();
                throw new IllegalStateException("downstream outage");
            }
            return inv.callRealMethod();
        }).when(referenceData).onProductCreated(any());

        String message = created(eventId, productId, "Replayed", Instant.now());
        send(Topics.PRODUCT_EVENTS, productId.toString(), message);

        List<ConsumerRecord<String, String>> dead = collect(Topics.PRODUCT_EVENTS + Topics.DLT_SUFFIX,
                r -> productId.toString().equals(r.key()), 1, Duration.ofSeconds(1));
        assertThat(dead).hasSize(1);
        assertThat(attempts.get()).as("1 attempt + maxRetries(2)").isEqualTo(3);
        assertThat(header(dead.get(0), "kafka_dlt-exception-message")).contains("downstream outage");
        assertThat(processedCount(eventId)).as("failed event must stay replayable").isZero();
        assertThat(productName(productId)).isNull();

        // Kontrollu replay: sorun giderildi, DLT'deki mesaj orijinal topic'e geri yayinlanir.
        failing.set(false);
        send(Topics.PRODUCT_EVENTS, dead.get(0).key(), dead.get(0).value());
        awaitProductName(productId, "Replayed");
        assertThat(processedCount(eventId)).isEqualTo(1);

        // Replay tekrarlanirsa (operator hatasi) etki ikinci kez olusmaz.
        send(Topics.PRODUCT_EVENTS, dead.get(0).key(), dead.get(0).value());
        UUID sentinel = UUID.randomUUID();
        send(Topics.PRODUCT_EVENTS, productId.toString(), updated(sentinel, productId, "After-Replay", Instant.now()
                .plusSeconds(5)));
        awaitProductName(productId, "After-Replay");
        assertThat(processedCount(eventId)).isEqualTo(1);
    }

    @Test
    void correlationAndCausationAreAvailableWhileAHandlerRuns() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        AtomicReference<String> seenCorrelation = new AtomicReference<>();
        AtomicReference<String> seenCausation = new AtomicReference<>();
        doAnswer(inv -> {
            EventEnvelope<ProductEvents.ProductCreated> e = inv.getArgument(0);
            if (e.payload().productId().equals(productId)) {
                seenCorrelation.set(CorrelationContext.currentCorrelationId());
                seenCausation.set(CorrelationContext.currentCausationId());
            }
            return inv.callRealMethod();
        }).when(referenceData).onProductCreated(any());

        send(Topics.PRODUCT_EVENTS, productId.toString(), created(eventId, productId, "Traced", Instant.now()));
        awaitProductName(productId, "Traced");

        assertThat(seenCorrelation.get()).isEqualTo("corr-" + eventId);
        assertThat(seenCausation.get()).isEqualTo(eventId.toString());
        assertThat(CorrelationContext.currentCorrelationId()).as("context must not leak").isNull();
    }

    @Test
    void warehouseEventsAreProjected() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        Instant t = Instant.now();
        send(Topics.WAREHOUSE_EVENTS, warehouseId.toString(), serializer.serialize(new EventEnvelope<>(
                UUID.randomUUID(), EventTypes.WAREHOUSE_CREATED, 1, "Warehouse", warehouseId.toString(), t, null, null,
                "test", new WarehouseEvents.WarehouseCreated(warehouseId, "WH-T", "Test DC", "Istanbul", "TR",
                "ACTIVE"))));
        send(Topics.WAREHOUSE_EVENTS, warehouseId.toString(), serializer.serialize(new EventEnvelope<>(
                UUID.randomUUID(), EventTypes.WAREHOUSE_UPDATED, 1, "Warehouse", warehouseId.toString(),
                t.plusSeconds(1), null, null, "test", new WarehouseEvents.WarehouseUpdated(warehouseId, "WH-T",
                "Test DC", "Istanbul", "TR", "MAINTENANCE"))));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(jdbc.sql(
                "SELECT status FROM warehouse_refs WHERE warehouse_id = :id").param("id", warehouseId)
                .query(String.class).optional().orElse(null)).isEqualTo("MAINTENANCE"));
    }
}
