package com.smartlogistics.inventory.domain.repository;

import com.smartlogistics.inventory.domain.model.StockItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Bakiye degisiklikleri tek bir kosullu SQL UPDATE ile atomik yapilir: kosul saglanmazsa satir degismez ve
 * Optional.empty() doner. Okuyup-kontrol edip-yazma (check-then-act) yoktur.
 */
public interface StockRepository {

    /** Satir yoksa 0 bakiyeyle olusturur (eszamanli cagrilarda guvenli). */
    void ensureExists(UUID warehouseId, UUID productId, Instant now);

    /** on_hand += delta; yalnizca sonuc >= reserved ise uygulanir. */
    Optional<StockItem> applyOnHandDelta(UUID warehouseId, UUID productId, BigDecimal delta, Instant now);

    /** reserved += quantity; yalnizca (onHand - reserved) >= quantity ise uygulanir. */
    Optional<StockItem> reserve(UUID warehouseId, UUID productId, BigDecimal quantity, Instant now);

    /** reserved -= quantity; yalnizca reserved >= quantity ise uygulanir. */
    Optional<StockItem> releaseReserved(UUID warehouseId, UUID productId, BigDecimal quantity, Instant now);

    Optional<StockItem> find(UUID warehouseId, UUID productId);

    PageResult<StockItem> search(UUID warehouseId, UUID productId, PageQuery pageQuery);
}
