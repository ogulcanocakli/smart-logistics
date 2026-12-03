-- Magaza: ilk surumde Order Service icinde sinirli bir teslimat noktasi modeli (blueprint 5.4).
CREATE TABLE stores (
    id         UUID         PRIMARY KEY,
    code       VARCHAR(32)  NOT NULL,
    name       VARCHAR(200) NOT NULL,
    city       VARCHAR(100) NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_stores_code UNIQUE (code)
);

CREATE SEQUENCE order_number_seq START 1;

CREATE TABLE orders (
    id                  UUID         PRIMARY KEY,
    order_number        VARCHAR(32)  NOT NULL,
    store_id            UUID         NOT NULL REFERENCES stores (id),
    warehouse_id        UUID         NOT NULL,                 -- baska servisin kaydi: FK yok
    status              VARCHAR(24)  NOT NULL,
    failure_reason      VARCHAR(64),
    cancellation_reason VARCHAR(255),
    idempotency_key     VARCHAR(128),
    request_fingerprint VARCHAR(64),
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,       -- optimistic lock: durum gecisleri surum kontrollu
    CONSTRAINT uq_orders_number UNIQUE (order_number),
    CONSTRAINT uq_orders_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_orders_status CHECK (status IN ('PENDING', 'RESERVING_STOCK', 'CONFIRMED', 'PREPARING',
        'READY_FOR_SHIPMENT', 'SHIPPED', 'DELIVERED', 'CANCELLATION_PENDING', 'CANCELLED', 'FAILED'))
);

CREATE INDEX idx_orders_status ON orders (status);
CREATE INDEX idx_orders_store ON orders (store_id);
CREATE INDEX idx_orders_created ON orders (created_at DESC);

CREATE TABLE order_items (
    id         UUID           PRIMARY KEY,
    order_id   UUID           NOT NULL REFERENCES orders (id),
    product_id UUID           NOT NULL,                        -- baska servisin kaydi: FK yok
    quantity   NUMERIC(14, 3) NOT NULL,
    unit       VARCHAR(16)    NOT NULL,
    CONSTRAINT uq_order_items_product UNIQUE (order_id, product_id),
    CONSTRAINT ck_order_items_quantity CHECK (quantity > 0)
);

-- Her durum gecisinde actor, zaman, onceki/yeni durum ve gerekce (blueprint 9.3).
CREATE TABLE order_status_history (
    seq         BIGSERIAL    PRIMARY KEY,
    order_id    UUID         NOT NULL REFERENCES orders (id),
    from_status VARCHAR(24),
    to_status   VARCHAR(24)  NOT NULL,
    actor       VARCHAR(128) NOT NULL,
    reason      VARCHAR(255),
    occurred_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_order_history_order ON order_status_history (order_id, seq);

-- Saga durumu. step: akisin neresinde; status: yasam dongusu; deadline_at: zaman asimi (takilan saga'lar icin).
CREATE TABLE saga_instances (
    id          UUID         PRIMARY KEY,
    order_id    UUID         NOT NULL REFERENCES orders (id),
    saga_type   VARCHAR(48)  NOT NULL,
    step        VARCHAR(32)  NOT NULL,
    status      VARCHAR(16)  NOT NULL,
    started_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    deadline_at TIMESTAMPTZ,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_saga_order UNIQUE (order_id),
    CONSTRAINT ck_saga_step CHECK (step IN ('STOCK_RESERVATION', 'FULFILLMENT', 'COMPENSATION')),
    CONSTRAINT ck_saga_status CHECK (status IN ('RUNNING', 'COMPENSATING', 'COMPLETED', 'CANCELLED', 'FAILED'))
);

CREATE INDEX idx_saga_overdue ON saga_instances (status, deadline_at) WHERE deadline_at IS NOT NULL;
