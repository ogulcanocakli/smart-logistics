package com.smartlogistics.warehouse.domain.model;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public class WarehouseLocation {

    private final UUID id;
    private final UUID warehouseId;
    private final String code;
    private final String zone;
    private final LocationType type;
    private final boolean active;
    private final Instant createdAt;
    private final Long version;

    private WarehouseLocation(UUID id, UUID warehouseId, String code, String zone, LocationType type,
                              boolean active, Instant createdAt, Long version) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.code = code;
        this.zone = zone;
        this.type = type;
        this.active = active;
        this.createdAt = createdAt;
        this.version = version;
    }

    public static WarehouseLocation create(UUID warehouseId, String code, String zone, LocationType type,
                                           Instant now) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Location code must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("Location type must not be null");
        }
        return new WarehouseLocation(UUID.randomUUID(), warehouseId, code.trim().toUpperCase(Locale.ROOT),
                zone == null || zone.isBlank() ? null : zone.trim(), type, true, now, null);
    }

    public static WarehouseLocation restore(UUID id, UUID warehouseId, String code, String zone,
                                            LocationType type, boolean active, Instant createdAt, Long version) {
        return new WarehouseLocation(id, warehouseId, code, zone, type, active, createdAt, version);
    }

    public UUID getId() { return id; }
    public UUID getWarehouseId() { return warehouseId; }
    public String getCode() { return code; }
    public String getZone() { return zone; }
    public LocationType getType() { return type; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Long getVersion() { return version; }
}
