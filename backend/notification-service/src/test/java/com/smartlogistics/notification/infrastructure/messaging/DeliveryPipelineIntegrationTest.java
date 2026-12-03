package com.smartlogistics.notification.infrastructure.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.notification.application.service.NotificationService;
import com.smartlogistics.notification.domain.exception.NotificationNotRetryableException;
import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.NotificationStatus;
import com.smartlogistics.notification.domain.repository.NotificationRepository;
import com.smartlogistics.notification.infrastructure.AbstractIntegrationTest;
import com.smartlogistics.notification.infrastructure.email.MockEmailSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Tum hat gercek Kafka + PostgreSQL + RabbitMQ ile: Kafka event'i -> bildirim satiri -> relay (yayin onayli) ->
 * RabbitMQ -> worker -> mock e-posta; basarisizlikta bloklayici retry, FAILED ve DLQ.
 */
@SpringBootTest(properties = {
        "notification.relay.interval=200ms", "notification.relay.requeue-after=3s",
        "notification.worker.initial-backoff=50ms", "notification.worker.max-backoff=100ms",
        "notification.worker.max-attempts=3"})
@org.springframework.context.annotation.Import(com.smartlogistics.security.testing.TestSecurityConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DeliveryPipelineIntegrationTest extends AbstractIntegrationTest {

    @Autowired NotificationService service;
    @Autowired NotificationRepository repository;
    @Autowired MockEmailSender emailSender;
    @Autowired RabbitQueuePublisher publisher;
    @Autowired RabbitTemplate rabbit;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired EventSerializer serializer;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM notification_subscriptions").update();
    }

    private Notification awaitStatus(UUID id, NotificationStatus status) {
        return await().atMost(30, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(200))
                .until(() -> repository.findById(id).orElseThrow(), n -> n.status() == status);
    }

    private long sentCount(UUID id) {
        return emailSender.sentMessages().stream().filter(m -> m.notificationId().equals(id)).count();
    }

    @Test
    void aQueuedTaskIsDeliveredAndMarkedSent() {
        Notification task = service.enqueueManual("ops@example.com", "Hello", "World");

        Notification sent = awaitStatus(task.id(), NotificationStatus.SENT);

        assertThat(sent.attempts()).isEqualTo(1);
        assertThat(sent.queuedAt()).isNotNull();
        assertThat(sent.sentAt()).isNotNull();
        assertThat(sent.lastError()).isNull();
        assertThat(emailSender.sentMessages()).anySatisfy(m -> {
            assertThat(m.notificationId()).isEqualTo(task.id());
            assertThat(m.to()).isEqualTo("ops@example.com");
            assertThat(m.subject()).isEqualTo("Hello");
        });
    }

    @Test
    void permanentFailuresRetryThenFailAndEndUpInTheDeadLetterQueue() {
        Notification task = service.enqueueManual("someone@fail.example", "Will fail", "body");

        Notification failed = awaitStatus(task.id(), NotificationStatus.FAILED);

        assertThat(failed.attempts()).as("blocking retries: initial attempt + 2 retries").isEqualTo(3);
        assertThat(failed.lastError()).contains("rejected");
        assertThat(sentCount(task.id())).isZero();
        Message dead = receiveDeadLetter(task.id());
        assertThat(dead).as("the message was dead-lettered").isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8))
                .as("broker messages carry only the notification id, never the recipient or content")
                .isEqualTo(task.id().toString());
    }

    @Test
    void aFailedTaskCanBeRetriedAndGoesThroughTheWholeCycleAgain() {
        Notification task = service.enqueueManual("someone@fail.example", "Will fail", "body");
        awaitStatus(task.id(), NotificationStatus.FAILED);

        Notification requeued = service.retry(task.id());

        assertThat(requeued.status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(requeued.attempts()).isZero();
        Notification again = awaitStatus(task.id(), NotificationStatus.FAILED);
        assertThat(again.attempts()).isEqualTo(3);
        assertThat(receiveDeadLetter(task.id())).isNotNull();
    }

    @Test
    void sentTasksCannotBeRetried() {
        Notification task = service.enqueueManual("ops@example.com", "Hi", "b");
        awaitStatus(task.id(), NotificationStatus.SENT);

        assertThatThrownBy(() -> service.retry(task.id())).isInstanceOf(NotificationNotRetryableException.class);
    }

    @Test
    void aDuplicateMessageNeverSendsTheEmailTwice() {
        Notification task = service.enqueueManual("ops@example.com", "Once", "b");
        awaitStatus(task.id(), NotificationStatus.SENT);

        publisher.publish(task.id()); // cift yayin / yeniden teslim simulasyonu
        publisher.publish(task.id());

        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
            assertThat(sentCount(task.id())).isEqualTo(1);
            assertThat(repository.findById(task.id()).orElseThrow().attempts()).isEqualTo(1);
        });
    }

    @Test
    void aMalformedMessageIsDeadLetteredImmediately() {
        rabbit.convertAndSend(RabbitTopology.EXCHANGE, RabbitTopology.ROUTING_KEY, "definitely-not-a-uuid");

        Message dead = null;
        for (int i = 0; i < 10 && dead == null; i++) {
            Message candidate = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 2_000);
            if (candidate != null && new String(candidate.getBody(), StandardCharsets.UTF_8).equals("definitely-not-a-uuid")) {
                dead = candidate;
            }
        }
        assertThat(dead).isNotNull();
    }

    @Test
    void aTaskStuckInQueuedBecauseItsMessageWasLostIsRequeuedAndDelivered() {
        Instant longAgo = Instant.now().minus(Duration.ofHours(1));
        Notification stuck = new Notification(UUID.randomUUID(), null, Notification.MANUAL, null, null, Channel.EMAIL,
                "lost@example.com", "Recovered", "body", NotificationStatus.QUEUED, 0, null, null, null, longAgo,
                longAgo, null, null, longAgo);
        repository.insert(stuck); // QUEUED ama kuyrukta mesaji yok

        Notification sent = awaitStatus(stuck.id(), NotificationStatus.SENT);

        assertThat(sentCount(stuck.id())).isEqualTo(1);
        assertThat(sent.sentAt()).isNotNull();
    }

    @Test
    void aKafkaOrderEventFlowsAllTheWayToAnEmailAndAnInboxEntry() throws Exception {
        UUID store = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        service.subscribe(Channel.EMAIL, "store-manager@example.com", EventTypes.ORDER_SHIPPED, store, "test");
        service.subscribe(Channel.IN_APP, user.toString(), EventTypes.ORDER_SHIPPED, store, "test");
        service.subscribe(Channel.EMAIL, "other-store@example.com", EventTypes.ORDER_SHIPPED, UUID.randomUUID(), "test");
        UUID orderId = UUID.randomUUID();
        EventEnvelope<OrderEvents.OrderShipped> envelope = new EventEnvelope<>(UUID.randomUUID(), EventTypes.ORDER_SHIPPED,
                1, "Order", orderId.toString(), Instant.now(), "corr-e2e", null, "test-order-service",
                new OrderEvents.OrderShipped(orderId, "ORD-E2E-1", UUID.randomUUID(), store));

        kafka.send(Topics.ORDER_EVENTS, orderId.toString(), serializer.serialize(envelope)).get(10, TimeUnit.SECONDS);

        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertThat(emailSender.sentMessages())
                .anySatisfy(m -> {
                    assertThat(m.to()).isEqualTo("store-manager@example.com");
                    assertThat(m.subject()).isEqualTo("Order ORD-E2E-1 is on its way");
                }));
        assertThat(jdbc.sql("SELECT status FROM notifications WHERE order_id = :o AND recipient = 'store-manager@example.com'")
                .param("o", orderId).query(String.class).single()).isEqualTo("SENT");
        assertThat(jdbc.sql("SELECT count(*) FROM notifications WHERE order_id = :o AND channel = 'IN_APP' "
                + "AND recipient = :u AND status = 'SENT'").param("o", orderId).param("u", user.toString())
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM notifications WHERE order_id = :o AND recipient = 'other-store@example.com'")
                .param("o", orderId).query(Long.class).single()).isZero();
    }

    /** DLQ'dan, verilen bildirim kimligine ait mesaji (varsa) alir; kuyrukta baska testlerin mesajlari da olabilir. */
    private Message receiveDeadLetter(UUID id) {
        for (int i = 0; i < 20; i++) {
            Message message = rabbit.receive(RabbitTopology.DEAD_LETTER_QUEUE, 1_500);
            if (message == null) {
                continue;
            }
            if (new String(message.getBody(), StandardCharsets.UTF_8).equals(id.toString())) {
                return message;
            }
        }
        return null;
    }
}
