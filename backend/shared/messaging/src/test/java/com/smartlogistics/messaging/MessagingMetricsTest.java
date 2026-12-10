package com.smartlogistics.messaging;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class MessagingMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MessagingMetrics metrics = new MessagingMetrics(registry);

    @Test
    void countersTrackOutboxDltAndDuplicates() {
        metrics.outboxPublished();
        metrics.outboxPublished();
        metrics.outboxFailed();
        metrics.deadLettered("order.events");
        metrics.deadLettered("order.events");
        metrics.deadLettered("product.events");
        metrics.duplicateIgnored("inventory-service");

        assertThat(registry.get("messaging.outbox.published").counter().count()).isEqualTo(2);
        assertThat(registry.get("messaging.outbox.publish.failures").counter().count()).isEqualTo(1);
        assertThat(registry.get("messaging.dlt.records").tag("topic", "order.events").counter().count()).isEqualTo(2);
        assertThat(registry.get("messaging.dlt.records").tag("topic", "product.events").counter().count()).isEqualTo(1);
        assertThat(registry.get("messaging.inbox.duplicates").tag("consumer", "inventory-service").counter().count())
                .isEqualTo(1);
    }

    @Test
    void backlogGaugeIsReadAtScrapeTime() {
        AtomicLong pending = new AtomicLong(3);
        metrics.registerOutboxBacklog(pending::get);

        assertThat(registry.get("messaging.outbox.pending").gauge().value()).isEqualTo(3);
        pending.set(42);
        assertThat(registry.get("messaging.outbox.pending").gauge().value()).isEqualTo(42);
    }
}
