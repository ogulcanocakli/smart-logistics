-- Stok bakiyesi. Negatif stok ve rezerve > fiziksel stok DB seviyesinde de engellenir.
CREATE TABLE stock_items (
    id                UUID           PRIMARY KEY,
    warehouse_id      UUID           NOT NULL,
    product_id        UUID           NOT NULL,
    on_hand_quantity  NUMERIC(14, 3) NOT NULL DEFAULT 0,
    reserved_quantity NUMERIC(14, 3) NOT NULL DEFAULT 0,
    version           BIGINT         NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ    NOT NULL,
    updated_at        TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_stock_items_wh_product UNIQUE (warehouse_id, product_id),
    CONSTRAINT ck_stock_on_hand_non_negative CHECK (on_hand_quantity >= 0),
    CONSTRAINT ck_stock_reserved_non_negative CHECK (reserved_quantity >= 0),
    CONSTRAINT ck_stock_reserved_le_on_hand CHECK (reserved_quantity <= on_hand_quantity)
);

-- Stok hareket defteri (ledger). Her bakiye degisikligi bir satir uretir.
-- on_hand_delta / reserved_delta toplamlari bakiyeye esit olmalidir (reconciliation).
CREATE TABLE stock_movements (
    id              UUID           PRIMARY KEY,
    warehouse_id    UUID           NOT NULL,
    product_id      UUID           NOT NULL,
    movement_type   VARCHAR(16)    NOT NULL,
    quantity        NUMERIC(14, 3) NOT NULL,
    on_hand_delta   NUMERIC(14, 3) NOT NULL,
    reserved_delta  NUMERIC(14, 3) NOT NULL,
    reference_id    UUID,
    reason          VARCHAR(255),
    idempotency_key VARCHAR(128),
    created_at      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ck_movements_type CHECK (movement_type IN ('IN', 'OUT', 'ADJUSTMENT', 'RESERVATION', 'RELEASE')),
    CONSTRAINT ck_movements_quantity_positive CHECK (quantity > 0),
    CONSTRAINT uq_movements_idempotency_key UNIQUE (idempotency_key)
);

CREATE INDEX idx_movements_wh_product_created ON stock_movements (warehouse_id, product_id, created_at DESC);
CREATE INDEX idx_movements_reference ON stock_movements (reference_id);

-- Siparis bazli rezervasyon satirlari. (order, warehouse, product) benzersizligi duplicate rezervasyonu engeller.
CREATE TABLE stock_reservations (
    id           UUID           PRIMARY KEY,
    order_id     UUID           NOT NULL,
    warehouse_id UUID           NOT NULL,
    product_id   UUID           NOT NULL,
    quantity     NUMERIC(14, 3) NOT NULL,
    status       VARCHAR(16)    NOT NULL,
    version      BIGINT         NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ    NOT NULL,
    updated_at   TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_reservation_order_wh_product UNIQUE (order_id, warehouse_id, product_id),
    CONSTRAINT ck_reservation_quantity_positive CHECK (quantity > 0),
    CONSTRAINT ck_reservation_status CHECK (status IN ('ACTIVE', 'RELEASED', 'CONSUMED'))
);

CREATE INDEX idx_reservations_wh_product ON stock_reservations (warehouse_id, product_id);
