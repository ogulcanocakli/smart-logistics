package com.smartlogistics.warehouse.infrastructure.persistence;

import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "warehouses")
class WarehouseEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "address_line")
    private String addressLine;

    @Column(nullable = false)
    private String city;

    @Column(nullable = false)
    private String country;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WarehouseStatus status;

    @Column(name = "capacity_m3")
    private BigDecimal capacityM3;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected WarehouseEntity() {
    }

    WarehouseEntity(UUID id) {
        this.id = id;
    }

    UUID getId() { return id; }
    String getCode() { return code; }
    void setCode(String code) { this.code = code; }
    String getName() { return name; }
    void setName(String name) { this.name = name; }
    String getAddressLine() { return addressLine; }
    void setAddressLine(String addressLine) { this.addressLine = addressLine; }
    String getCity() { return city; }
    void setCity(String city) { this.city = city; }
    String getCountry() { return country; }
    void setCountry(String country) { this.country = country; }
    WarehouseStatus getStatus() { return status; }
    void setStatus(WarehouseStatus status) { this.status = status; }
    BigDecimal getCapacityM3() { return capacityM3; }
    void setCapacityM3(BigDecimal capacityM3) { this.capacityM3 = capacityM3; }
    Instant getCreatedAt() { return createdAt; }
    void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
    void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    Long getVersion() { return version; }
}
