-- Milestone 5: sevkiyat entegrasyonu. Siparis, olusturulan sevkiyatin kimligini tutar (baska servisin kaydi: FK yok).
ALTER TABLE orders ADD COLUMN shipment_id UUID;

-- Saga'ya SHIPMENT_CREATION adimi eklenir (stok rezerve edildi, sevkiyatin planlanmasi bekleniyor).
ALTER TABLE saga_instances DROP CONSTRAINT ck_saga_step;
ALTER TABLE saga_instances ADD CONSTRAINT ck_saga_step
    CHECK (step IN ('STOCK_RESERVATION', 'SHIPMENT_CREATION', 'FULFILLMENT', 'COMPENSATION'));
