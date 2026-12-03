package com.smartlogistics.events;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class InventoryEvents {

    private InventoryEvents() {
    }

    /** Fiziksel stok degisti (giris/cikis/duzeltme). Sonuc bakiyesini de tasir. */
    public record StockAdjusted(UUID movementId, UUID warehouseId, UUID productId, String movementType,
                                BigDecimal quantity, BigDecimal onHandDelta, BigDecimal onHandQuantity,
                                BigDecimal reservedQuantity, UUID referenceId) {
    }

    public record Item(UUID productId, BigDecimal quantity) {
    }

    /** Bir siparis icin stok rezerve edildi. */
    public record InventoryReserved(UUID orderId, UUID warehouseId, List<Item> items) {
    }

    /** Bir siparisin rezervasyonlari serbest birakildi (compensation veya iptal). */
    public record InventoryReleased(UUID orderId, UUID warehouseId, List<Item> items) {
    }
}
