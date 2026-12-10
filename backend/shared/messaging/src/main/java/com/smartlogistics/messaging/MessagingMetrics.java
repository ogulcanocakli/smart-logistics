package com.smartlogistics.messaging;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.util.function.Supplier;

/**
 * Mesajlasma metrikleri (Prometheus: {@code messaging_*}). Etiketler dusuk kardinaliteli tutulur: topic ve consumer
 * adi sabit kumeden gelir, olay/aggregate kimligi asla etiket olmaz.
 */
public class MessagingMetrics {

    /** Kayit yapmayan varsayilan (birim testleri ve izleme olmayan kullanim). */
    public static final MessagingMetrics NOOP = new MessagingMetrics(new SimpleMeterRegistry());

    private final MeterRegistry registry;
    private final Counter outboxPublished;
    private final Counter outboxFailed;

    public MessagingMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.outboxPublished = Counter.builder("messaging.outbox.published")
                .description("Outbox events acknowledged by the broker").register(registry);
        this.outboxFailed = Counter.builder("messaging.outbox.publish.failures")
                .description("Outbox publish attempts that failed (retried with backoff)").register(registry);
    }

    /** Yayinlanmayi bekleyen outbox satiri sayisi (backlog) - tarama aninda hesaplanir. */
    public void registerOutboxBacklog(Supplier<Number> pending) {
        io.micrometer.core.instrument.Gauge.builder("messaging.outbox.pending", pending)
                .description("Outbox rows not yet published (backlog)").register(registry);
    }

    public void outboxPublished() {
        outboxPublished.increment();
    }

    public void outboxFailed() {
        outboxFailed.increment();
    }

    /** DLT'ye yazilan kayit ("DLQ message count"). */
    public void deadLettered(String topic) {
        Counter.builder("messaging.dlt.records").description("Records dead-lettered after retries or as non-retryable")
                .tag("topic", topic).register(registry).increment();
    }

    public void duplicateIgnored(String consumer) {
        Counter.builder("messaging.inbox.duplicates").description("Redelivered events dropped by the inbox")
                .tag("consumer", consumer).register(registry).increment();
    }
}
