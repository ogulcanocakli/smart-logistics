CREATE TABLE categories (
    id          UUID         PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_categories_name UNIQUE (name)
);

CREATE TABLE products (
    id          UUID         PRIMARY KEY,
    sku         VARCHAR(64)  NOT NULL,
    barcode     VARCHAR(64),
    name        VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    category_id UUID         REFERENCES categories (id),
    unit        VARCHAR(16)  NOT NULL,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_products_sku     UNIQUE (sku),
    CONSTRAINT uq_products_barcode UNIQUE (barcode),
    CONSTRAINT ck_products_unit    CHECK (unit IN ('PIECE', 'KG', 'GRAM', 'LITER', 'BOX', 'PALLET'))
);

CREATE INDEX idx_products_category ON products (category_id);
CREATE INDEX idx_products_active   ON products (active);
