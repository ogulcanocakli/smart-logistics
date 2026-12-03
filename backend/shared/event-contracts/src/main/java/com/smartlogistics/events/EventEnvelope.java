package com.smartlogistics.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Tum domain event'lerinin ortak zarfi (bkz. docs/events/README.md).
 *
 * <ul>
 *   <li>{@code eventId}: benzersiz; tuketicilerin idempotency anahtari.</li>
 *   <li>{@code eventVersion}: payload sozlesmesinin surumu; breaking change yeni surum gerektirir.</li>
 *   <li>{@code aggregateId}: Kafka partition key'i; ayni aggregate'in event sirasi korunur.</li>
 *   <li>{@code correlationId}: istek/is akisi boyunca sabit; {@code causationId}: bu event'i tetikleyen event'in id'si.</li>
 * </ul>
 */
public record EventEnvelope<T>(UUID eventId, String eventType, int eventVersion, String aggregateType,
                               String aggregateId, Instant occurredAt, String correlationId, String causationId,
                               String producer, T payload) {

    public <R> EventEnvelope<R> withPayload(R newPayload) {
        return new EventEnvelope<>(eventId, eventType, eventVersion, aggregateType, aggregateId, occurredAt,
                correlationId, causationId, producer, newPayload);
    }
}
