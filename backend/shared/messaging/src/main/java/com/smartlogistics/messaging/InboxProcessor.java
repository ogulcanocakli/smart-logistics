package com.smartlogistics.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;

/**
 * Idempotent consumer. "Islendi" kaydi ve is etkisi AYNI transaction'dadir:
 * is basarisiz olursa kayit da geri alinir (retry mumkun); basarili olursa kayit ve etki birlikte kalicidir.
 * Ayni event'i eszamanli isleyen iki tuketici varsa ikincisi birincinin commit'ini bekler ve tekrar olarak elenir.
 */
public class InboxProcessor implements EventProcessing {

    private static final Logger log = LoggerFactory.getLogger(InboxProcessor.class);

    private final ProcessedEventRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final MessagingMetrics metrics;

    public InboxProcessor(ProcessedEventRepository repository, PlatformTransactionManager txManager, Clock clock) {
        this(repository, txManager, clock, MessagingMetrics.NOOP);
    }

    public InboxProcessor(ProcessedEventRepository repository, PlatformTransactionManager txManager, Clock clock,
                          MessagingMetrics metrics) {
        this.metrics = metrics;
        this.repository = repository;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /** @return true: event islendi; false: tekrar (daha once islenmisti), work calistirilmadi. */
    @Override
    public boolean process(String consumer, UUID eventId, String eventType, Runnable work) {
        Boolean processed = tx.execute(status -> {
            if (!repository.markProcessed(eventId, consumer, eventType, clock.instant())) {
                return false;
            }
            work.run();
            return true;
        });
        if (Boolean.FALSE.equals(processed)) {
            metrics.duplicateIgnored(consumer);
            log.info("Duplicate event ignored consumer={} eventId={} type={}", consumer, eventId, eventType);
        }
        return Boolean.TRUE.equals(processed);
    }
}
