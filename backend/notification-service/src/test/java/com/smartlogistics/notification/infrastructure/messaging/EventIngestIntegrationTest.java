package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.notification.application.service.NotificationDeliveryService;
import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Subscription;
import com.smartlogistics.notification.domain.repository.SubscriptionRepository;
import com.smartlogistics.notification.infrastructure.AbstractIntegrationTest;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Kafka'dan gelen siparis event'lerinin bildirim gorevlerine donusmesi (Kafka/RabbitMQ'ya gerek duymadan tuketici cagrilir). */
class EventIngestIntegrationTest extends AbstractIntegrationTest {

    @Autowired OrderEventsConsumer consumer;
    @Autowired EventSerializer serializer;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired NotificationDeliveryService delivery;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM notifications").update();
        jdbc.sql("DELETE FROM notification_subscriptions").update();
        jdbc.sql("DELETE FROM processed_events").update();
    }

    private void subscribe(Channel channel, String target, String eventType, UUID store) {
        subscriptions.insert(new Subscription(UUID.randomUUID(), channel, target, eventType, store, "test", Instant.now()));
    }

    private UUID shipped(UUID eventId, UUID store, String orderNumber) {
        UUID orderId = UUID.randomUUID();
        EventEnvelope<OrderEvents.OrderShipped> envelope = new EventEnvelope<>(eventId, EventTypes.ORDER_SHIPPED, 1,
                "Order", orderId.toString(), Instant.now(), "corr-1", null, "test-order-service",
                new OrderEvents.OrderShipped(orderId, orderNumber, UUID.randomUUID(), store));
        deliver(envelope);
        return orderId;
    }

    private void deliver(EventEnvelope<?> envelope) {
        consumer.onMessage(new ConsumerRecord<>(Topics.ORDER_EVENTS, 0, 0L, envelope.aggregateId(),
                serializer.serialize(envelope)));
    }

    private long count(String where) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE " + where).query(Long.class).single();
    }

    @Test
    void anEventCreatesOneNotificationPerMatchingSubscriptionAndIgnoresTheRest() {
        UUID store = UUID.randomUUID();
        subscribe(Channel.EMAIL, "all-stores@example.com", "OrderShipped", null);
        subscribe(Channel.EMAIL, "this-store@example.com", "OrderShipped", store);
        subscribe(Channel.EMAIL, "other-store@example.com", "OrderShipped", UUID.randomUUID());
        subscribe(Channel.EMAIL, "delivered-only@example.com", "OrderDelivered", null);

        UUID orderId = shipped(UUID.randomUUID(), store, "ORD-77");

        assertThat(jdbc.sql("SELECT recipient FROM notifications ORDER BY recipient").query(String.class).list())
                .containsExactly("all-stores@example.com", "this-store@example.com");
        assertThat(jdbc.sql("SELECT subject FROM notifications LIMIT 1").query(String.class).single())
                .isEqualTo("Order ORD-77 is on its way");
        assertThat(count("status = 'PENDING' AND channel = 'EMAIL' AND order_id = CAST('" + orderId + "' AS uuid) "
                + "AND store_id = CAST('" + store + "' AS uuid) AND event_type = 'OrderShipped'")).isEqualTo(2);
    }

    @Test
    void inAppNotificationsAreVisibleImmediatelyWithoutTheQueue() {
        UUID user = UUID.randomUUID();
        subscribe(Channel.IN_APP, user.toString(), "OrderShipped", null);

        shipped(UUID.randomUUID(), UUID.randomUUID(), "ORD-1");

        assertThat(count("channel = 'IN_APP' AND status = 'SENT' AND sent_at IS NOT NULL AND recipient = '" + user + "'"))
                .isEqualTo(1);
        assertThat(count("status = 'PENDING'")).isZero();
    }

    @Test
    void theSameEventDeliveredTwiceNeverCreatesDuplicates() {
        subscribe(Channel.EMAIL, "a@example.com", "OrderShipped", null);
        UUID eventId = UUID.randomUUID();

        shipped(eventId, UUID.randomUUID(), "ORD-1");
        shipped(eventId, UUID.randomUUID(), "ORD-1"); // kafka yeniden teslimi

        assertThat(count("1 = 1")).isEqualTo(1);
    }

    @Test
    void dedupeKeyAlsoProtectsWhenTheInboxRecordIsMissing() {
        subscribe(Channel.EMAIL, "a@example.com", "OrderShipped", null);
        UUID eventId = UUID.randomUUID();
        shipped(eventId, UUID.randomUUID(), "ORD-1");
        jdbc.sql("DELETE FROM processed_events").update(); // inbox kaydi yok (ornegin temizlik)

        shipped(eventId, UUID.randomUUID(), "ORD-1");

        assertThat(count("1 = 1")).as("(eventId, subscription) unique key").isEqualTo(1);
    }

    @Test
    void everyOrderLifecycleEventTypeIsHandled() {
        subscribe(Channel.EMAIL, "a@example.com", "OrderCreated", null);
        subscribe(Channel.EMAIL, "a@example.com", "OrderFailed", null);
        subscribe(Channel.EMAIL, "a@example.com", "OrderCancelled", null);
        subscribe(Channel.EMAIL, "a@example.com", "OrderDelivered", null);
        UUID order = UUID.randomUUID();
        UUID store = UUID.randomUUID();
        AtomicInteger n = new AtomicInteger();
        List.of(
                env(EventTypes.ORDER_CREATED, order, new OrderEvents.OrderCreated(order, "ORD-5", store, UUID.randomUUID(), List.of())),
                env(EventTypes.ORDER_FAILED, order, new OrderEvents.OrderFailed(order, "ORD-5", "INSUFFICIENT_STOCK", "x", store)),
                env(EventTypes.ORDER_CANCELLED, order, new OrderEvents.OrderCancelled(order, "ORD-5", "customer\r\nBcc: x@y.zz", store)),
                env(EventTypes.ORDER_DELIVERED, order, new OrderEvents.OrderDelivered(order, "ORD-5", UUID.randomUUID(), store)))
                .forEach(e -> {
                    deliver(e);
                    n.incrementAndGet();
                });

        assertThat(count("1 = 1")).isEqualTo(n.get());
        assertThat(jdbc.sql("SELECT body FROM notifications WHERE event_type = 'OrderFailed'").query(String.class).single())
                .contains("INSUFFICIENT_STOCK");
        assertThat(jdbc.sql("SELECT body FROM notifications WHERE event_type = 'OrderCancelled'").query(String.class).single())
                .doesNotContain("\r").doesNotContain("\n");
    }

    private <T> EventEnvelope<T> env(String type, UUID order, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), type, 1, "Order", order.toString(), Instant.now(), "corr-2", null,
                "test-order-service", payload);
    }

    @Test
    void eventsWithoutAStoreOnlyMatchAllStoresSubscriptions() {
        subscribe(Channel.EMAIL, "all@example.com", "OrderShipped", null);
        subscribe(Channel.EMAIL, "scoped@example.com", "OrderShipped", UUID.randomUUID());

        shipped(UUID.randomUUID(), null, "ORD-OLD"); // eski surum mesaji: storeId yok

        assertThat(jdbc.sql("SELECT recipient FROM notifications").query(String.class).list())
                .containsExactly("all@example.com");
    }

    @Test
    void unrelatedEventTypesAreIgnoredWithoutCreatingAnything() {
        subscribe(Channel.EMAIL, "a@example.com", "OrderShipped", null);
        UUID order = UUID.randomUUID();

        deliver(env(EventTypes.ORDER_CONFIRMED, order, new OrderEvents.OrderConfirmed(order, "ORD-1", UUID.randomUUID(),
                UUID.randomUUID(), "S", "Store", "City", List.of())));

        assertThat(count("1 = 1")).isZero();
    }

    // ------------------------------------------------------------------ relay: yayin hatasi

    @Test
    void aFailingQueuePublishLeavesTheTaskPendingAndStopsTheRound() {
        subscribe(Channel.EMAIL, "a@example.com", "OrderShipped", null);
        subscribe(Channel.EMAIL, "b@example.com", "OrderShipped", null);
        subscribe(Channel.EMAIL, "c@example.com", "OrderShipped", null);
        shipped(UUID.randomUUID(), UUID.randomUUID(), "ORD-1");
        AtomicInteger calls = new AtomicInteger();

        int queued = delivery.relayPending(id -> {
            if (calls.incrementAndGet() == 2) {
                throw new IllegalStateException("broker unavailable");
            }
        });

        assertThat(queued).isEqualTo(1);
        assertThat(calls).hasValue(2); // 3. denenmedi: tur durdu
        assertThat(count("status = 'QUEUED'")).isEqualTo(1);
        assertThat(count("status = 'PENDING'")).isEqualTo(2);
        // broker donunce kalanlar bir sonraki turda kuyruga alinir
        assertThat(delivery.relayPending(id -> { })).isEqualTo(2);
        assertThat(count("status = 'PENDING'")).isZero();
    }

    /**
     * Regresyon (canli compose kosusunda bulundu): mesaj hemen tuketilse bile (worker, yayinla ayni anda calisir) gorev
     * islenebilmeli. Yayin commit'ten once yapilirsa worker satiri henuz PENDING gorur, mesaji bosuna ack eder.
     */
    @Test
    void aMessageConsumedTheInstantItIsPublishedFindsTheTaskAlreadyQueued() {
        subscribe(Channel.EMAIL, "instant@example.com", "OrderShipped", null);
        shipped(UUID.randomUUID(), UUID.randomUUID(), "ORD-RACE");

        int published = delivery.relayPending(delivery::deliver);

        assertThat(published).isEqualTo(1);
        assertThat(count("status = 'SENT' AND recipient = 'instant@example.com'")).isEqualTo(1);
    }
}
