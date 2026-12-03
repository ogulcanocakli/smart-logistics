package com.smartlogistics.shipment.application.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Serbest alanli takip noktasi verisi: yalnizca duz degerler ve guvenli anahtarlar. */
class TrackingValidationTest {

    @Test
    void acceptsFlatStringNumberAndBooleanValues() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("temperatureC", 4.5);
        input.put("sealed", true);
        input.put("driverNote", "door jammed");
        input.put("stopNumber", 3);

        assertThat(ShipmentService.validAttributes(input)).containsExactlyEntriesOf(input);
    }

    @Test
    void nullOrEmptyBecomesEmpty() {
        assertThat(ShipmentService.validAttributes(null)).isEmpty();
        assertThat(ShipmentService.validAttributes(Map.of())).isEmpty();
    }

    @Test
    void rejectsNestedStructures() {
        assertThatThrownBy(() -> ShipmentService.validAttributes(Map.of("nested", Map.of("a", 1))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("string, number or boolean");
        assertThatThrownBy(() -> ShipmentService.validAttributes(Map.of("list", List.of(1, 2))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnsafeOrMalformedNamesThatCouldBreakQueries() {
        for (String bad : List.of("$set", "a.b", "", "1abc", "with space", "x".repeat(65), "a-b")) {
            assertThatThrownBy(() -> ShipmentService.validAttributes(Map.of(bad, "v")))
                    .as("name '" + bad + "'").isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsTooManyAttributesAndTooLongValues() {
        Map<String, Object> tooMany = new HashMap<>();
        for (int i = 0; i <= ShipmentService.MAX_ATTRIBUTES; i++) {
            tooMany.put("k" + i, i);
        }
        assertThatThrownBy(() -> ShipmentService.validAttributes(tooMany)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShipmentService.validAttributes(Map.of("note", "x".repeat(501))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShipmentService.validAttributes(new HashMap<>(java.util.Collections.singletonMap("n", null))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trackingTypeMustBeUpperSnakeCase() {
        assertThat(ShipmentService.TRACKING_TYPE.matcher("CHECKPOINT").matches()).isTrue();
        assertThat(ShipmentService.TRACKING_TYPE.matcher("TEMPERATURE_READING").matches()).isTrue();
        assertThat(ShipmentService.TRACKING_TYPE.matcher("checkpoint").matches()).isFalse();
        assertThat(ShipmentService.TRACKING_TYPE.matcher("A").matches()).isFalse();
        assertThat(ShipmentService.TRACKING_TYPE.matcher("BAD TYPE").matches()).isFalse();
    }

    @Test
    void lifecycleTypesAreStableNames() {
        assertThat(ShipmentService.lifecycleType(com.smartlogistics.shipment.domain.model.ShipmentStatus.CREATED)).isEqualTo("SHIPMENT_CREATED");
        assertThat(ShipmentService.lifecycleType(com.smartlogistics.shipment.domain.model.ShipmentStatus.READY)).isEqualTo("READY_FOR_DISPATCH");
        assertThat(ShipmentService.lifecycleType(com.smartlogistics.shipment.domain.model.ShipmentStatus.DELIVERED)).isEqualTo("DELIVERED");
    }
}
