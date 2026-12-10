package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.observability.CorrelationContext;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Event'i DOGRUDAN Kafka'ya gondermez; domain verisiyle ayni transaction'da outbox_events'e yazar.
 * Transaction commit olursa event kesin yayinlanir (relay), rollback olursa hic yazilmaz.
 */
public class OutboxEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxEventPublisher.class);

    private final OutboxRepository repository;
    private final EventSerializer serializer;
    private final Clock clock;
    private final String producer;
    private final Tracer tracer;

    public OutboxEventPublisher(OutboxRepository repository, EventSerializer serializer, Clock clock,
                                String producer) {
        this(repository, serializer, clock, producer, null);
    }

    /** @param tracer null olabilir (izleme kapali/yok): trace baglami saklanmaz */
    public OutboxEventPublisher(OutboxRepository repository, EventSerializer serializer, Clock clock,
                                String producer, Tracer tracer) {
        this.tracer = tracer;
        this.repository = repository;
        this.serializer = serializer;
        this.clock = clock;
        this.producer = producer;
    }

    /** @return olusturulan event'in id'si */
    public UUID publish(String topic, String aggregateType, String aggregateId, String eventType, int eventVersion,
                        Object payload) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Events must be published inside the business transaction "
                    + "(Transactional Outbox); no active transaction for " + eventType);
        }
        Instant now = Instant.now(clock);
        String correlationId = CorrelationContext.currentOrNew();
        EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.randomUUID(), eventType, eventVersion,
                aggregateType, aggregateId, now, correlationId, CorrelationContext.currentCausationId(),
                producer, payload);
        repository.insert(envelope.eventId(), aggregateType, aggregateId, eventType, eventVersion, topic,
                serializer.serialize(envelope), correlationId, TraceContexts.currentTraceparent(tracer), now);
        log.debug("Outbox event recorded type={} aggregate={} eventId={}", eventType, aggregateId,
                envelope.eventId());
        return envelope.eventId();
    }
}
