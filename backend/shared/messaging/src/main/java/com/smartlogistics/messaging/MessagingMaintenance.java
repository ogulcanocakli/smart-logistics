package com.smartlogistics.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;

/** Yayinlanmis outbox satirlarini ve eski inbox kayitlarini retention suresinden sonra temizler. */
public class MessagingMaintenance {

    private static final Logger log = LoggerFactory.getLogger(MessagingMaintenance.class);

    private final OutboxRepository outbox;
    private final ProcessedEventRepository processed;
    private final MessagingProperties properties;
    private final Clock clock;

    public MessagingMaintenance(OutboxRepository outbox, ProcessedEventRepository processed,
                                MessagingProperties properties, Clock clock) {
        this.outbox = outbox;
        this.processed = processed;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${messaging.cleanup-interval:1h}", initialDelayString = "${messaging.cleanup-interval:1h}")
    void cleanup() {
        try {
            int outboxRows = outbox.deletePublishedBefore(clock.instant().minus(properties.outbox().retention()));
            int inboxRows = processed.deleteBefore(clock.instant().minus(properties.inbox().retention()));
            if (outboxRows > 0 || inboxRows > 0) {
                log.info("Messaging cleanup removed {} outbox and {} inbox rows", outboxRows, inboxRows);
            }
        } catch (RuntimeException e) {
            log.warn("Messaging cleanup failed: {}", e.toString());
        }
    }
}
