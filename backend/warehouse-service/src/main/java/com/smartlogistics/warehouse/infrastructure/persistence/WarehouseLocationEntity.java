package com.smartlogistics.warehouse.infrastructure.persistence;

import com.smartlogistics.warehouse.domain.model.LocationType;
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
@Table(name = "warehouse_locations")
class WarehouseLocationEntity {

    @Id
    private UUID id;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(nullable = false)
    private String code;

    private String zone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LocationType type;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    private Long version;

    protected WarehouseLocationEntity() {
    }

    WarehouseLocationEntity(UUID id) {
        this.id = id;
    }

    UUID getId() { return id; }
    UUID getWarehouseId() { return warehouseId; }
    void setWarehouseId(UUID warehouseId) { this.warehouseId = warehouseId; }
    String getCode() { return code; }
    void setCode(String code) { this.code = code; }
    String getZone() { return zone; }
    void setZone(String zone) { this.zone = zone; }
    LocationType getType() { return type; }
    void setType(LocationType type) { this.type = type; }
    boolean isActive() { return active; }
    void setActive(boolean active) { this.active = active; }
    Instant getCreatedAt() { return createdAt; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    Long getVersion() { return version; }
}
