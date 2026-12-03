-- Transactional Outbox: domain degisikligiyle ayni transaction'da yazilir, relay Kafka'ya iletir (ADR-006).
CREATE TABLE outbox_events (
    seq             BIGSERIAL    PRIMARY KEY,               -- yayin sirasi (aggregate bazinda sira garantisi icin)
    id              UUID         NOT NULL,                  -- = eventId
    aggregate_type  VARCHAR(64)  NOT NULL,
    aggregate_id    VARCHAR(128) NOT NULL,                  -- Kafka partition key
    event_type      VARCHAR(64)  NOT NULL,
    event_version   INT          NOT NULL,
    topic           VARCHAR(128) NOT NULL,
    payload         JSONB        NOT NULL,                  -- tam event zarfi
    correlation_id  VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ,
    attempt_count   INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL,
    last_error      VARCHAR(500),
    CONSTRAINT uq_outbox_event_id UNIQUE (id)
);

CREATE INDEX idx_outbox_pending_by_aggregate ON outbox_events (aggregate_id, seq) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_due ON outbox_events (next_attempt_at, seq) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_published_at ON outbox_events (published_at) WHERE published_at IS NOT NULL;

-- Inbox (idempotent consumer)
CREATE TABLE processed_events (
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(128) NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (event_id, consumer)
);

CREATE INDEX idx_processed_events_processed_at ON processed_events (processed_at);
