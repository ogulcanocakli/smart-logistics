package com.smartlogistics.inventory.domain.repository;

import com.smartlogistics.inventory.domain.model.StockMovement;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface StockMovementRepository {

    /** idempotency_key benzersizligi ihlal edilirse DuplicateKeyException firlatir. */
    void insert(StockMovement movement);

    Optional<StockMovement> findByIdempotencyKey(String key);

    PageResult<StockMovement> search(UUID warehouseId, UUID productId, UUID referenceId, PageQuery pageQuery);

    /** Reconciliation icin: bir stok kaleminin defter toplamlari. */
    LedgerTotals totals(UUID warehouseId, UUID productId);

    record LedgerTotals(BigDecimal onHand, BigDecimal reserved) {
    }
}
