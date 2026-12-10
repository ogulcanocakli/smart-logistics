package com.smartlogistics.messaging;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Outbox'taki yayinlanmamis satirlari Kafka'ya iletir (at-least-once).
 * Satirlar broker onayi (ack) alinmadan "yayinlandi" isaretlenmez; commit'ten once cokme olursa satir tekrar
 * gonderilir -> tuketiciler inbox ile tekrarlari eler.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final MessagingProperties.Outbox config;
    private final Clock clock;
    private final MessagingMetrics metrics;

    public OutboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafka,
                       PlatformTransactionManager txManager, MessagingProperties properties, Clock clock) {
        this(repository, kafka, txManager, properties, clock, MessagingMetrics.NOOP);
    }

    public OutboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafka,
                       PlatformTransactionManager txManager, MessagingProperties properties, Clock clock,
                       MessagingMetrics metrics) {
        this.metrics = metrics;
        this.repository = repository;
        this.kafka = kafka;
        this.tx = new TransactionTemplate(txManager);
        this.config = properties.outbox();
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.relay.poll-interval:500ms}")
    void poll() {
        try {
            drain();
        } catch (RuntimeException e) {
            log.warn("Outbox relay cycle failed, will retry: {}", e.toString());
        }
    }

    /** Alinabilir satir kalmayana kadar batch'leri yayinlar. */
    public int drain() {
        int total = 0;
        int claimed;
        do {
            claimed = publishBatch();
            total += claimed;
        } while (claimed > 0 && !Thread.currentThread().isInterrupted());
        return total;
    }

    /** @return bu batch'te alinan satir sayisi (basarisiz olanlar dahil) */
    public int publishBatch() {
        Integer claimed = tx.execute(status -> {
            List<OutboxRow> rows = repository.claimBatch(clock.instant(), config.batchSize());
            if (rows.isEmpty()) {
                return 0;
            }
            // Ayni aggregate'ten bir batch'te en fazla bir satir geldigi icin gonderimleri pipeline'lamak sirayi bozmaz.
            Map<OutboxRow, CompletableFuture<SendResult<String, String>>> inFlight = new LinkedHashMap<>();
            for (OutboxRow row : rows) {
                inFlight.put(row, send(row));
            }
            List<Throwable> failures = new ArrayList<>();
            for (Map.Entry<OutboxRow, CompletableFuture<SendResult<String, String>>> entry : inFlight.entrySet()) {
                OutboxRow row = entry.getKey();
                try {
                    entry.getValue().get(config.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                    repository.markPublished(row.id(), clock.instant());
                    metrics.outboxPublished();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return rows.size();
                } catch (ExecutionException | TimeoutException | RuntimeException e) {
                    Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                    failures.add(cause);
                    recordFailure(row, cause);
                }
            }
            if (!failures.isEmpty()) {
                log.warn("Outbox relay: {} of {} events could not be published (will retry with backoff)",
                        failures.size(), rows.size());
            }
            return rows.size();
        });
        return claimed == null ? 0 : claimed;
    }

    private CompletableFuture<SendResult<String, String>> send(OutboxRow row) {
        try {
            ProducerRecord<String, String> record = new ProducerRecord<>(row.topic(), null, row.aggregateId(),
                    row.payload());
            header(record, "eventId", row.id().toString());
            header(record, "eventType", row.eventType());
            header(record, "eventVersion", Integer.toString(row.eventVersion()));
            if (row.correlationId() != null) {
                header(record, "correlationId", row.correlationId());
            }
            if (TraceContexts.isValid(row.traceContext())) {
                // Olay yazilirken gecerli olan iz: tuketici ayni trace'in devamina baglanir (ADR-018).
                header(record, TraceContexts.HEADER, row.traceContext());
            }
            return kafka.send(record);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static void header(ProducerRecord<String, String> record, String key, String value) {
        record.headers().add(new RecordHeader(key, value.getBytes(StandardCharsets.UTF_8)));
    }

    private void recordFailure(OutboxRow row, Throwable error) {
        metrics.outboxFailed();
        int attempts = row.attemptCount() + 1;
        Instant next = clock.instant().plus(backoff(attempts));
        repository.markFailed(row.id(), attempts, next, error.toString());
        log.warn("Outbox event {} ({}) publish failed (attempt {}): {}", row.id(), row.eventType(), attempts,
                error.toString());
    }

    /** minBackoff * 2^(attempts-1), maxBackoff ile sinirli. */
    Duration backoff(int attempts) {
        long factor = 1L << Math.min(Math.max(attempts - 1, 0), 20);
        Duration delay = config.minBackoff().multipliedBy(factor);
        return delay.compareTo(config.maxBackoff()) > 0 ? config.maxBackoff() : delay;
    }
}
