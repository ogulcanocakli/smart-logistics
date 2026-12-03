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

-- Inbox (idempotent consumer): is etkisiyle ayni transaction'da yazilir; ayni event ikinci kez uygulanmaz.
CREATE TABLE processed_events (
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(128) NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (event_id, consumer)
);

CREATE INDEX idx_processed_events_processed_at ON processed_events (processed_at);

-- Product/Warehouse event'lerinden beslenen yerel referans modelleri (servisler arasi senkron cagri yok).
-- last_event_at: sirasi bozuk gelen eski event'in yeni durumu ezmesini engeller.
CREATE TABLE product_refs (
    product_id    UUID         PRIMARY KEY,
    sku           VARCHAR(64)  NOT NULL,
    name          VARCHAR(200),
    active        BOOLEAN      NOT NULL,
    last_event_at TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL
);

CREATE TABLE warehouse_refs (
    warehouse_id  UUID         PRIMARY KEY,
    code          VARCHAR(32)  NOT NULL,
    name          VARCHAR(200),
    status        VARCHAR(16)  NOT NULL,
    last_event_at TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL
);
