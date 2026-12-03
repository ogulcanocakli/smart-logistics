CREATE SEQUENCE shipment_number_seq START 1;

-- Sevkiyat: PostgreSQL tek dogruluk kaynagidir (durum + durum gecmisi). Esnek takip verisi MongoDB'dedir (ADR-009).
CREATE TABLE shipments (
    id                  UUID         PRIMARY KEY,
    shipment_number     VARCHAR(32)  NOT NULL,
    order_id            UUID         NOT NULL,                  -- baska servisin kaydi: FK yok
    order_number        VARCHAR(32)  NOT NULL,
    warehouse_id        UUID         NOT NULL,
    store_id            UUID,
    destination_name    VARCHAR(200),
    destination_city    VARCHAR(100),
    status              VARCHAR(16)  NOT NULL,
    carrier             VARCHAR(100),                           -- tasiyici/arac bilgileri simulasyondur; sevk aninda girilir
    vehicle_plate       VARCHAR(32),
    driver_name         VARCHAR(100),
    package_count       INT,
    dispatched_at       TIMESTAMPTZ,
    delivered_at        TIMESTAMPTZ,
    received_by         VARCHAR(200),
    cancellation_reason VARCHAR(255),
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,        -- optimistic lock: durum gecisleri surum kontrollu
    CONSTRAINT uq_shipments_number UNIQUE (shipment_number),
    CONSTRAINT uq_shipments_order UNIQUE (order_id),            -- siparis basina tek sevkiyat (idempotent olusturma)
    CONSTRAINT ck_shipments_status CHECK (status IN ('CREATED', 'READY', 'DISPATCHED', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT ck_shipments_package_count CHECK (package_count IS NULL OR package_count >= 1)
);

CREATE INDEX idx_shipments_status ON shipments (status);
CREATE INDEX idx_shipments_created ON shipments (created_at DESC);

CREATE TABLE shipment_items (
    id          UUID           PRIMARY KEY,
    shipment_id UUID           NOT NULL REFERENCES shipments (id),
    product_id  UUID           NOT NULL,                        -- baska servisin kaydi: FK yok
    quantity    NUMERIC(14, 3) NOT NULL,
    unit        VARCHAR(16)    NOT NULL,
    CONSTRAINT uq_shipment_items_product UNIQUE (shipment_id, product_id),
    CONSTRAINT ck_shipment_items_quantity CHECK (quantity > 0)
);

-- Operasyon gecmisi: her durum gecisinde actor, zaman, onceki/yeni durum ve gerekce.
CREATE TABLE shipment_status_history (
    seq         BIGSERIAL    PRIMARY KEY,
    shipment_id UUID         NOT NULL REFERENCES shipments (id),
    from_status VARCHAR(16),
    to_status   VARCHAR(16)  NOT NULL,
    actor       VARCHAR(128) NOT NULL,
    reason      VARCHAR(255),
    occurred_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_shipment_history_shipment ON shipment_status_history (shipment_id, seq);
