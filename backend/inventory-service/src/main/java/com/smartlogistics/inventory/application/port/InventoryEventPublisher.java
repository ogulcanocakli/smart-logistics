package com.smartlogistics.inventory.application.port;

import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.model.StockMovement;
import com.smartlogistics.inventory.domain.model.StockReservation;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Stok domain event'lerini yayinlar. Cagri, bakiyeyi degistiren transaction icinde olmalidir
 * (Transactional Outbox): commit olursa event garanti yayinlanir, rollback olursa hic olusmaz.
 */
public interface InventoryEventPublisher {

    void stockAdjusted(StockMovement movement, StockItem stockAfter);

    void inventoryReserved(UUID orderId, UUID warehouseId, List<StockReservation> reservations);

    /** Yalnizca bu islemde gercekten serbest birakilan satirlar verilmelidir (idempotent no-op'lar verilmez). */
    void inventoryReleased(List<StockReservation> released);

    /**
     * Saga compensation onayi: siparis icin serbest birakilacak rezervasyon yoktu (rezervasyon hic olusmamis veya
     * zaten serbest birakilmis). Siparis servisinin iptali tamamlayabilmesi icin yine de InventoryReleased yayinlanir
     * (warehouseId null, items bos).
     */
    void inventoryReleaseAcknowledged(UUID orderId);

    /** Rezervasyon is kurali nedeniyle yapilamadi; teknik hata degil, saga sonucudur. */
    void inventoryReservationFailed(UUID orderId, UUID warehouseId, String reason, UUID productId,
                                    BigDecimal requested, BigDecimal available);
}
