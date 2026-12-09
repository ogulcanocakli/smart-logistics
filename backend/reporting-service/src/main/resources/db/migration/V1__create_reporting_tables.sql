-- Reporting read model: olaylardan beslenen, sorgu icin duzenlenmis olgu tablolari. Ana veri kaynagi DEGILDIR:
-- Kafka olaylarindan bastan yeniden olusturulabilir (ADR-016). Tum guncellemeler SIRAYA DUYARSIZ ve idempotenttir
-- (durum yalnizca daha yuksek dereceye ilerler, zaman damgalari ilk degeri korur, stok DELTA olarak toplanir).

CREATE TABLE order_facts (
    order_id        UUID         PRIMARY KEY,
    order_number    VARCHAR(32),
    store_id        UUID,
    warehouse_id    UUID,
    status          VARCHAR(32)  NOT NULL,
    status_rank     INT          NOT NULL,
    item_count      INT,
    total_quantity  NUMERIC(18, 3),
    failure_reason  VARCHAR(256),                      -- FAILED/CANCELLED nedeni
    created_at      TIMESTAMPTZ,
    confirmed_at    TIMESTAMPTZ,
    ready_at        TIMESTAMPTZ,
    shipped_at      TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    terminated_at   TIMESTAMPTZ,                       -- FAILED veya CANCELLED oldugu an
    event_at        TIMESTAMPTZ  NOT NULL              -- uygulanan en yeni olayin zamani
);
CREATE INDEX idx_order_facts_status ON order_facts (status);
CREATE INDEX idx_order_facts_created ON order_facts (created_at);
CREATE INDEX idx_order_facts_delivered ON order_facts (delivered_at);
CREATE INDEX idx_order_facts_terminated ON order_facts (terminated_at);

CREATE TABLE shipment_facts (
    shipment_id      UUID         PRIMARY KEY,
    order_id         UUID,
    shipment_number  VARCHAR(32),
    warehouse_id     UUID,
    store_id         UUID,
    status           VARCHAR(16)  NOT NULL,
    status_rank      INT          NOT NULL,
    carrier          VARCHAR(100),
    package_count    INT,
    created_at       TIMESTAMPTZ,
    ready_at         TIMESTAMPTZ,
    dispatched_at    TIMESTAMPTZ,
    delivered_at     TIMESTAMPTZ,
    cancelled_at     TIMESTAMPTZ,
    event_at         TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_shipment_facts_status ON shipment_facts (status);
CREATE INDEX idx_shipment_facts_created ON shipment_facts (created_at);

-- Depo/urun bazinda stok: olaylarin DELTA'larindan toplanir (toplama sirayi onemsemez); reserved gecici olarak negatif
-- gorunebilir (iade olayi rezervasyondan once islenirse) ve olaylar tamamlaninca duzelir.
CREATE TABLE stock_levels (
    warehouse_id UUID           NOT NULL,
    product_id   UUID           NOT NULL,
    on_hand      NUMERIC(18, 3) NOT NULL DEFAULT 0,
    reserved     NUMERIC(18, 3) NOT NULL DEFAULT 0,
    event_at     TIMESTAMPTZ    NOT NULL,
    PRIMARY KEY (warehouse_id, product_id)
);

CREATE TABLE warehouse_refs (
    warehouse_id UUID         PRIMARY KEY,
    code         VARCHAR(32),
    name         VARCHAR(200),
    city         VARCHAR(100),
    country      VARCHAR(100),
    status       VARCHAR(32),
    event_at     TIMESTAMPTZ  NOT NULL                -- en yeni olay kazanir (tam goruntu)
);

-- Verinin ne kadar guncel oldugunu gosterir (nihai tutarlilik gorunur olsun): uygulanan en yeni olayin zamani.
CREATE TABLE projection_checkpoint (
    name          VARCHAR(64) PRIMARY KEY,
    last_event_at TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL
);
