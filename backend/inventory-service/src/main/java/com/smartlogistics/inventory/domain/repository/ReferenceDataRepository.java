package com.smartlogistics.inventory.domain.repository;

import java.time.Instant;
import java.util.UUID;

/**
 * Product/Warehouse event'lerinden beslenen yerel referans modeli. Upsert'ler yalnizca daha yeni (veya ayni anli)
 * event icin uygulanir; sirasi bozuk gelen eski event yeni durumu ezmez.
 */
public interface ReferenceDataRepository {

    void upsertProduct(UUID productId, String sku, String name, boolean active, Instant eventTime, Instant now);

    /** Urun bilinmiyorsa yalnizca sku ve pasif durumla olusturur. */
    void markProductInactive(UUID productId, String sku, Instant eventTime, Instant now);

    void upsertWarehouse(UUID warehouseId, String code, String name, String status, Instant eventTime, Instant now);

    boolean productKnown(UUID productId);

    boolean warehouseKnown(UUID warehouseId);

    /** @return product_refs.active; urun bilinmiyorsa null */
    Boolean productActive(UUID productId);

    String warehouseStatus(UUID warehouseId);
}
