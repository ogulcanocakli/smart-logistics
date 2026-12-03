package com.smartlogistics.warehouse.domain;

import com.smartlogistics.warehouse.domain.model.LocationType;
import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseLocation;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WarehouseTest {

    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

    @Test
    void createDefaultsToActiveAndNormalizesCode() {
        Warehouse w = Warehouse.create(" wh-ist-01 ", "Istanbul DC", null, "Istanbul", "TR", null, null, NOW);

        assertThat(w.getCode()).isEqualTo("WH-IST-01");
        assertThat(w.getStatus()).isEqualTo(WarehouseStatus.ACTIVE);
        assertThat(w.isOperational()).isTrue();
    }

    @Test
    void maintenanceWarehouseIsNotOperational() {
        Warehouse w = Warehouse.create("WH-1", "DC", null, "Ankara", "TR", WarehouseStatus.MAINTENANCE, null, NOW);

        assertThat(w.isOperational()).isFalse();
    }

    @Test
    void createRejectsNegativeCapacity() {
        assertThatThrownBy(() -> Warehouse.create("WH-1", "DC", null, "Ankara", "TR", null,
                new BigDecimal("-1"), NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createRejectsBlankCity() {
        assertThatThrownBy(() -> Warehouse.create("WH-1", "DC", null, " ", "TR", null, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void locationCodeIsNormalized() {
        WarehouseLocation l = WarehouseLocation.create(UUID.randomUUID(), " a-01-b ", " ", LocationType.SHELF, NOW);

        assertThat(l.getCode()).isEqualTo("A-01-B");
        assertThat(l.getZone()).isNull();
        assertThat(l.isActive()).isTrue();
    }
}
