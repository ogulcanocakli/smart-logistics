package com.smartlogistics.inventory.application.port;

import com.smartlogistics.inventory.domain.model.StockItem;

import java.util.Optional;
import java.util.UUID;

/**
 * Stok okuma cache'i (cache-aside). Yalnizca GET icin kullanilir; rezervasyon/duzeltme kararlari asla
 * cache'e dayanmaz. Implementasyonlar hata durumunda istisna firlatmamali, bos donmelidir.
 */
public interface StockCache {

    Optional<StockItem> get(UUID warehouseId, UUID productId);

    void put(StockItem item);

    void evict(UUID warehouseId, UUID productId);
}
