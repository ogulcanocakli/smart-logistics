package com.smartlogistics.product.infrastructure.persistence;

import com.smartlogistics.product.domain.model.Unit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "products")
class ProductEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String sku;

    @Column(unique = true)
    private String barcode;

    @Column(nullable = false)
    private String name;

    private String description;

    /** Ayni servis icindeki iliski; FK migration'da tanimli, entity'de sadece deger tutulur. */
    @Column(name = "category_id")
    private UUID categoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Unit unit;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected ProductEntity() {
    }

    ProductEntity(UUID id) {
        this.id = id;
    }

    UUID getId() { return id; }
    String getSku() { return sku; }
    void setSku(String sku) { this.sku = sku; }
    String getBarcode() { return barcode; }
    void setBarcode(String barcode) { this.barcode = barcode; }
    String getName() { return name; }
    void setName(String name) { this.name = name; }
    String getDescription() { return description; }
    void setDescription(String description) { this.description = description; }
    UUID getCategoryId() { return categoryId; }
    void setCategoryId(UUID categoryId) { this.categoryId = categoryId; }
    Unit getUnit() { return unit; }
    void setUnit(Unit unit) { this.unit = unit; }
    boolean isActive() { return active; }
    void setActive(boolean active) { this.active = active; }
    Instant getCreatedAt() { return createdAt; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
    void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    Long getVersion() { return version; }
}
