package com.smartlogistics.messaging;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** processed_events (inbox) tablosu. Anahtar: (event_id, consumer). */
public class ProcessedEventRepository {

    private final JdbcClient jdbc;

    public ProcessedEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true: ilk kez islendi (satir eklendi); false: daha once islenmis. */
    public boolean markProcessed(UUID eventId, String consumer, String eventType, Instant now) {
        return jdbc.sql("""
                        INSERT INTO processed_events (event_id, consumer, event_type, processed_at)
                        VALUES (:eventId, :consumer, :eventType, :now)
                        ON CONFLICT (event_id, consumer) DO NOTHING
                        """)
                .param("eventId", eventId).param("consumer", consumer).param("eventType", eventType)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update() == 1;
    }

    public int deleteBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM processed_events WHERE processed_at < :cutoff")
                .param("cutoff", OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC)).update();
    }
}
