CREATE TABLE warehouses (
    id           UUID          PRIMARY KEY,
    code         VARCHAR(32)   NOT NULL,
    name         VARCHAR(200)  NOT NULL,
    address_line VARCHAR(300),
    city         VARCHAR(100)  NOT NULL,
    country      VARCHAR(100)  NOT NULL,
    status       VARCHAR(16)   NOT NULL,
    capacity_m3  NUMERIC(14, 2),
    created_at   TIMESTAMPTZ   NOT NULL,
    updated_at   TIMESTAMPTZ   NOT NULL,
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uq_warehouses_code UNIQUE (code),
    CONSTRAINT ck_warehouses_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'MAINTENANCE')),
    CONSTRAINT ck_warehouses_capacity CHECK (capacity_m3 IS NULL OR capacity_m3 >= 0)
);

CREATE TABLE warehouse_locations (
    id           UUID         PRIMARY KEY,
    warehouse_id UUID         NOT NULL REFERENCES warehouses (id),
    code         VARCHAR(32)  NOT NULL,
    zone         VARCHAR(64),
    type         VARCHAR(16)  NOT NULL,
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ  NOT NULL,
    version      BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_locations_warehouse_code UNIQUE (warehouse_id, code),
    CONSTRAINT ck_locations_type CHECK (type IN ('ZONE', 'AISLE', 'SHELF', 'BIN', 'DOCK'))
);

CREATE INDEX idx_warehouses_status ON warehouses (status);
