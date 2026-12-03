-- Bildirim gorevleri. Bu tablo ayni zamanda RabbitMQ icin "outbox"tur: PENDING satirlari relay tarafindan kuyruga
-- iletilir (Kafka event'i -> satir ayni transaction'da; satir -> RabbitMQ ayri adimda, at-least-once).
CREATE TABLE notifications (
    id              UUID         PRIMARY KEY,
    dedupe_key      VARCHAR(100),                              -- "<eventId>:<subscriptionId>": ayni event'ten tekrar olusmaz
    event_type      VARCHAR(64)  NOT NULL,                     -- siparis event'i turu veya MANUAL
    source_event_id UUID,
    correlation_id  VARCHAR(64),
    channel         VARCHAR(16)  NOT NULL,
    recipient       VARCHAR(320) NOT NULL,                     -- e-posta adresi veya kullanici id'si (IN_APP)
    subject         VARCHAR(200) NOT NULL,
    body            VARCHAR(2000) NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(300),
    order_id        UUID,
    store_id        UUID,
    created_at      TIMESTAMPTZ  NOT NULL,
    queued_at       TIMESTAMPTZ,
    sent_at         TIMESTAMPTZ,
    read_at         TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_notifications_dedupe UNIQUE (dedupe_key),
    CONSTRAINT ck_notifications_channel CHECK (channel IN ('EMAIL', 'IN_APP')),
    CONSTRAINT ck_notifications_status CHECK (status IN ('PENDING', 'QUEUED', 'SENT', 'FAILED'))
);

CREATE INDEX idx_notifications_pending ON notifications (created_at) WHERE status = 'PENDING';
CREATE INDEX idx_notifications_status ON notifications (status, created_at DESC);
CREATE INDEX idx_notifications_inbox ON notifications (recipient, created_at DESC) WHERE channel = 'IN_APP';

-- Abonelikler: hangi event turu icin kime (hangi kanalda) bildirim gidecegi. store_id bos ise tum magazalar.
CREATE TABLE notification_subscriptions (
    id          UUID         PRIMARY KEY,
    channel     VARCHAR(16)  NOT NULL,
    target      VARCHAR(320) NOT NULL,                         -- e-posta adresi veya kullanici id'si (IN_APP)
    event_type  VARCHAR(64)  NOT NULL,
    store_id    UUID,
    created_by  VARCHAR(128) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_subscriptions_channel CHECK (channel IN ('EMAIL', 'IN_APP'))
);

CREATE UNIQUE INDEX uq_subscriptions ON notification_subscriptions
    (channel, lower(target), event_type, COALESCE(store_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE INDEX idx_subscriptions_event ON notification_subscriptions (event_type);
