package com.smartlogistics.warehouse.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public class Warehouse {

    private final UUID id;
    private String code;
    private String name;
    private String addressLine;
    private String city;
    private String country;
    private WarehouseStatus status;
    private BigDecimal capacityM3;
    private final Instant createdAt;
    private Instant updatedAt;
    private final Long version;

    private Warehouse(UUID id, String code, String name, String addressLine, String city, String country,
                      WarehouseStatus status, BigDecimal capacityM3, Instant createdAt, Instant updatedAt,
                      Long version) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.addressLine = addressLine;
        this.city = city;
        this.country = country;
        this.status = status;
        this.capacityM3 = capacityM3;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    public static Warehouse create(String code, String name, String addressLine, String city, String country,
                                   WarehouseStatus status, BigDecimal capacityM3, Instant now) {
        return new Warehouse(UUID.randomUUID(), normalizeCode(code), requireText(name, "name"), addressLine,
                requireText(city, "city"), requireText(country, "country"),
                status == null ? WarehouseStatus.ACTIVE : status, requireCapacity(capacityM3), now, now, null);
    }

    public static Warehouse restore(UUID id, String code, String name, String addressLine, String city,
                                    String country, WarehouseStatus status, BigDecimal capacityM3,
                                    Instant createdAt, Instant updatedAt, Long version) {
        return new Warehouse(id, code, name, addressLine, city, country, status, capacityM3,
                createdAt, updatedAt, version);
    }

    public void update(String code, String name, String addressLine, String city, String country,
                       WarehouseStatus status, BigDecimal capacityM3, Instant now) {
        this.code = normalizeCode(code);
        this.name = requireText(name, "name");
        this.addressLine = addressLine;
        this.city = requireText(city, "city");
        this.country = requireText(country, "country");
        if (status == null) {
            throw new IllegalArgumentException("Warehouse status must not be null");
        }
        this.status = status;
        this.capacityM3 = requireCapacity(capacityM3);
        this.updatedAt = now;
    }

    public boolean isOperational() {
        return status == WarehouseStatus.ACTIVE;
    }

    private static String normalizeCode(String code) {
        return requireText(code, "code").toUpperCase(Locale.ROOT);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Warehouse " + field + " must not be blank");
        }
        return value.trim();
    }

    private static BigDecimal requireCapacity(BigDecimal capacity) {
        if (capacity != null && capacity.signum() < 0) {
            throw new IllegalArgumentException("Warehouse capacity must not be negative");
        }
        return capacity;
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getAddressLine() { return addressLine; }
    public String getCity() { return city; }
    public String getCountry() { return country; }
    public WarehouseStatus getStatus() { return status; }
    public BigDecimal getCapacityM3() { return capacityM3; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
