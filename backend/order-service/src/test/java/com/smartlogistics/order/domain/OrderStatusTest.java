package com.smartlogistics.order.domain;

import com.smartlogistics.order.domain.model.OrderStatus;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.smartlogistics.order.domain.model.OrderStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Durum makinesi: butun (from, to) ciftleri blueprint 9.3'teki tabloyla birebir karsilastirilir. */
class OrderStatusTest {

    private static final Map<OrderStatus, Set<OrderStatus>> EXPECTED = Map.of(
            PENDING, EnumSet.of(RESERVING_STOCK, CANCELLED),
            RESERVING_STOCK, EnumSet.of(CONFIRMED, FAILED, CANCELLATION_PENDING),
            CONFIRMED, EnumSet.of(PREPARING, CANCELLATION_PENDING),
            PREPARING, EnumSet.of(READY_FOR_SHIPMENT, CANCELLATION_PENDING),
            READY_FOR_SHIPMENT, EnumSet.of(SHIPPED),
            SHIPPED, EnumSet.of(DELIVERED),
            CANCELLATION_PENDING, EnumSet.of(CANCELLED, FAILED),
            DELIVERED, EnumSet.noneOf(OrderStatus.class),
            CANCELLED, EnumSet.noneOf(OrderStatus.class),
            FAILED, EnumSet.noneOf(OrderStatus.class));

    @Test
    void everyPairMatchesTheTransitionTable() {
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                assertThat(from.canTransitionTo(to))
                        .as(from + " -> " + to)
                        .isEqualTo(EXPECTED.get(from).contains(to));
            }
        }
    }

    @Test
    void terminalStatesHaveNoExit() {
        assertThat(EnumSet.of(DELIVERED, CANCELLED, FAILED)).allMatch(OrderStatus::isTerminal);
        assertThat(EnumSet.complementOf(EnumSet.of(DELIVERED, CANCELLED, FAILED))).noneMatch(OrderStatus::isTerminal);
    }

    @Test
    void onlyEarlyStatesAreCancellable() {
        assertThat(EnumSet.of(PENDING, RESERVING_STOCK, CONFIRMED, PREPARING)).allMatch(OrderStatus::isCancellable);
        assertThat(EnumSet.of(READY_FOR_SHIPMENT, SHIPPED, DELIVERED, CANCELLATION_PENDING, CANCELLED, FAILED))
                .noneMatch(OrderStatus::isCancellable);
    }

    @Test
    void everyStatusIsReachableFromPending() {
        Set<OrderStatus> reached = EnumSet.of(PENDING);
        boolean grew = true;
        while (grew) {
            Set<OrderStatus> next = EnumSet.copyOf(reached);
            reached.forEach(s -> next.addAll(s.allowedNext()));
            grew = next.size() > reached.size();
            reached = next;
        }
        assertThat(reached).containsExactlyInAnyOrder(OrderStatus.values());
    }
}
