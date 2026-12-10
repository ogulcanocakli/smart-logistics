package com.smartlogistics.messaging;

import java.util.UUID;

/** Yayinlanmayi bekleyen outbox satiri. payload, tam event zarfinin JSON'idur. */
public record OutboxRow(long seq, UUID id, String aggregateId, String topic, String eventType, int eventVersion,
                        String payload, String correlationId, int attemptCount, String traceContext) {
}
