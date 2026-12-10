package com.smartlogistics.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** outbox_events tablosu erisimi. Tablo her servisin kendi database'indedir (Flyway ile servis olusturur). */
public class OutboxRepository {

    private final JdbcClient jdbc;

    public OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime ts(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    public void insert(UUID id, String aggregateType, String aggregateId, String eventType, int eventVersion,
                       String topic, String payloadJson, String correlationId, Instant now) {
        insert(id, aggregateType, aggregateId, eventType, eventVersion, topic, payloadJson, correlationId, null, now);
    }

    /** @param traceContext olay yazilirken gecerli W3C {@code traceparent} (yoksa null) */
    public void insert(UUID id, String aggregateType, String aggregateId, String eventType, int eventVersion,
                       String topic, String payloadJson, String correlationId, String traceContext, Instant now) {
        jdbc.sql("""
                        INSERT INTO outbox_events (id, aggregate_type, aggregate_id, event_type, event_version, topic,
                                                   payload, correlation_id, trace_context, created_at, next_attempt_at)
                        VALUES (:id, :aggregateType, :aggregateId, :eventType, :eventVersion, :topic,
                                CAST(:payload AS jsonb), :correlationId, :traceContext, :now, :now)
                        """)
                .param("id", id).param("aggregateType", aggregateType).param("aggregateId", aggregateId)
                .param("eventType", eventType).param("eventVersion", eventVersion).param("topic", topic)
                .param("payload", payloadJson).param("correlationId", correlationId, java.sql.Types.VARCHAR)
                .param("traceContext", traceContext, java.sql.Types.VARCHAR)
                .param("now", ts(now))
                .update();
    }

    /**
     * Yayinlanacak satirlari kilitleyerek alir (cagri bir transaction icinde olmalidir).
     * <ul>
     *   <li>{@code FOR UPDATE SKIP LOCKED}: birden fazla relay instance'i ayni satiri almaz.</li>
     *   <li>{@code NOT EXISTS}: ayni aggregate'in daha eski yayinlanmamis (veya baska instance'ta kilitli) satiri
     *       varsa sonrakini almaz -> aggregate bazinda sira korunur.</li>
     * </ul>
     */
    public List<OutboxRow> claimBatch(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT o.seq, o.id, o.aggregate_id, o.topic, o.event_type, o.event_version,
                               CAST(o.payload AS text) AS payload, o.correlation_id, o.attempt_count,
                               o.trace_context
                          FROM outbox_events o
                         WHERE o.published_at IS NULL
                           AND o.next_attempt_at <= :now
                           AND NOT EXISTS (SELECT 1 FROM outbox_events p
                                            WHERE p.aggregate_id = o.aggregate_id
                                              AND p.published_at IS NULL
                                              AND p.seq < o.seq)
                         ORDER BY o.seq
                         LIMIT :limit
                           FOR UPDATE OF o SKIP LOCKED
                        """)
                .param("now", ts(now)).param("limit", limit)
                .query((rs, i) -> new OutboxRow(rs.getLong("seq"), rs.getObject("id", UUID.class),
                        rs.getString("aggregate_id"), rs.getString("topic"), rs.getString("event_type"),
                        rs.getInt("event_version"), rs.getString("payload"), rs.getString("correlation_id"),
                        rs.getInt("attempt_count"), rs.getString("trace_context")))
                .list();
    }

    public void markPublished(UUID id, Instant now) {
        jdbc.sql("UPDATE outbox_events SET published_at = :now, last_error = NULL WHERE id = :id")
                .param("now", ts(now)).param("id", id).update();
    }

    public void markFailed(UUID id, int attemptCount, Instant nextAttemptAt, String error) {
        jdbc.sql("""
                        UPDATE outbox_events SET attempt_count = :attempts, next_attempt_at = :next, last_error = :error
                         WHERE id = :id
                        """)
                .param("attempts", attemptCount).param("next", ts(nextAttemptAt))
                .param("error", error == null ? null : error.substring(0, Math.min(error.length(), 500)),
                        java.sql.Types.VARCHAR)
                .param("id", id).update();
    }

    public long countPending() {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE published_at IS NULL")
                .query(Long.class).single();
    }

    public int deletePublishedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM outbox_events WHERE published_at IS NOT NULL AND published_at < :cutoff")
                .param("cutoff", ts(cutoff)).update();
    }
}
