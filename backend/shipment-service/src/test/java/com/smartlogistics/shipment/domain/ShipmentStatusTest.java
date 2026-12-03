package com.smartlogistics.shipment.domain;

import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.smartlogistics.shipment.domain.model.ShipmentStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Butun (from, to) ciftleri beklenen gecis tablosuyla birebir karsilastirilir. */
class ShipmentStatusTest {

    private static final Map<ShipmentStatus, Set<ShipmentStatus>> EXPECTED = Map.of(
            CREATED, EnumSet.of(READY, CANCELLED),
            READY, EnumSet.of(DISPATCHED, CANCELLED),
            DISPATCHED, EnumSet.of(DELIVERED),
            DELIVERED, EnumSet.noneOf(ShipmentStatus.class),
            CANCELLED, EnumSet.noneOf(ShipmentStatus.class));

    @Test
    void everyPairMatchesTheTransitionTable() {
        for (ShipmentStatus from : ShipmentStatus.values()) {
            for (ShipmentStatus to : ShipmentStatus.values()) {
                assertThat(from.canTransitionTo(to)).as(from + " -> " + to).isEqualTo(EXPECTED.get(from).contains(to));
            }
        }
    }

    @Test
    void terminalAndCancellableStates() {
        assertThat(EnumSet.of(DELIVERED, CANCELLED)).allMatch(ShipmentStatus::isTerminal);
        assertThat(EnumSet.of(CREATED, READY, DISPATCHED)).noneMatch(ShipmentStatus::isTerminal);
        assertThat(EnumSet.of(CREATED, READY)).allMatch(ShipmentStatus::isCancellable);
        assertThat(EnumSet.of(DISPATCHED, DELIVERED, CANCELLED)).noneMatch(ShipmentStatus::isCancellable);
    }

    @Test
    void allowedNextIsACopyAndMatchesTheTable() {
        Set<ShipmentStatus> next = CREATED.allowedNext();
        next.clear();

        assertThat(CREATED.allowedNext()).containsExactlyInAnyOrder(READY, CANCELLED);
    }
}
