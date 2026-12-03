package com.smartlogistics.product.domain.model;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Product aggregate. Is kurallari burada; persistence detaylari
 * infrastructure katmaninda kalir.
 */
public class Product {

    private final UUID id;
    private String sku;
    private String barcode;
    private String name;
    private String description;
    private UUID categoryId;
    private Unit unit;
    private boolean active;
    private final Instant createdAt;
    private Instant updatedAt;
    private final Long version;

    private Product(UUID id, String sku, String barcode, String name, String description, UUID categoryId,
                    Unit unit, boolean active, Instant createdAt, Instant updatedAt, Long version) {
        this.id = id;
        this.sku = sku;
        this.barcode = barcode;
        this.name = name;
        this.description = description;
        this.categoryId = categoryId;
        this.unit = unit;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    public static Product create(String sku, String barcode, String name, String description,
                                 UUID categoryId, Unit unit, boolean active, Instant now) {
        return new Product(UUID.randomUUID(), normalizeSku(sku), blankToNull(barcode), requireText(name, "name"),
                description, categoryId, requireUnit(unit), active, now, now, null);
    }

    public static Product restore(UUID id, String sku, String barcode, String name, String description,
                                  UUID categoryId, Unit unit, boolean active,
                                  Instant createdAt, Instant updatedAt, Long version) {
        return new Product(id, sku, barcode, name, description, categoryId, unit, active,
                createdAt, updatedAt, version);
    }

    public void update(String sku, String barcode, String name, String description,
                       UUID categoryId, Unit unit, boolean active, Instant now) {
        this.sku = normalizeSku(sku);
        this.barcode = blankToNull(barcode);
        this.name = requireText(name, "name");
        this.description = description;
        this.categoryId = categoryId;
        this.unit = requireUnit(unit);
        this.active = active;
        this.updatedAt = now;
    }

    /** @return true if the state actually changed. */
    public boolean deactivate(Instant now) {
        if (!active) {
            return false;
        }
        this.active = false;
        this.updatedAt = now;
        return true;
    }

    private static String normalizeSku(String sku) {
        return requireText(sku, "sku").toUpperCase(Locale.ROOT);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Product " + field + " must not be blank");
        }
        return value.trim();
    }

    private static Unit requireUnit(Unit unit) {
        if (unit == null) {
            throw new IllegalArgumentException("Product unit must not be null");
        }
        return unit;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public UUID getId() { return id; }
    public String getSku() { return sku; }
    public String getBarcode() { return barcode; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public UUID getCategoryId() { return categoryId; }
    public Unit getUnit() { return unit; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
