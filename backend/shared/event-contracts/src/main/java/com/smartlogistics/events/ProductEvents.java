package com.smartlogistics.events;

import java.util.UUID;

/** product.events payload'lari. Enum benzeri alanlar String'dir: yeni deger eklenmesi tuketicileri kirmasin. */
public final class ProductEvents {

    private ProductEvents() {
    }

    public record ProductCreated(UUID productId, String sku, String barcode, String name, UUID categoryId,
                                 String unit, boolean active) {
    }

    /** Guncel urun goruntusunun tamamini tasir (delta degil). */
    public record ProductUpdated(UUID productId, String sku, String barcode, String name, UUID categoryId,
                                 String unit, boolean active) {
    }

    public record ProductDeactivated(UUID productId, String sku) {
    }
}
