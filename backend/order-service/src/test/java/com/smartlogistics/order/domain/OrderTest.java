package com.smartlogistics.order.domain;

import com.smartlogistics.order.domain.exception.InvalidOrderTransitionException;
import com.smartlogistics.order.domain.exception.OrderNotCancellableException;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderItem;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.StatusChange;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private static final Instant T0 = Instant.parse("2026-12-03T12:00:00Z");

    private static OrderItem item(String quantity) {
        return new OrderItem(UUID.randomUUID(), new BigDecimal(quantity), "PIECE");
    }

    private static Order newOrder() {
        return Order.create("ORD-1", UUID.randomUUID(), UUID.randomUUID(), List.of(item("2"), item("3.5")), null, null,
                "api", T0);
    }

    private static Order reserving() {
        Order o = newOrder();
        o.startStockReservation("saga", T0.plusSeconds(1));
        return o;
    }

    // ------------------------------------------------------------ olusturma ve dogrulama

    @Test
    void newOrderIsPendingWithInitialHistory() {
        Order o = newOrder();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(o.getHistory()).hasSize(1);
        assertThat(o.getHistory().get(0).from()).isNull();
        assertThat(o.getHistory().get(0).to()).isEqualTo(OrderStatus.PENDING);
        assertThat(o.getHistory().get(0).actor()).isEqualTo("api");
        assertThat(o.totalQuantity()).isEqualByComparingTo("5.5");
    }

    @Test
    void quantitiesAreNormalizedToThreeDecimals() {
        Order o = Order.create("ORD-1", UUID.randomUUID(), UUID.randomUUID(), List.of(item("2")), null, null, "api", T0);

        assertThat(o.getItems().get(0).quantity().scale()).isEqualTo(3);
    }

    @Test
    void rejectsInvalidItems() {
        UUID store = UUID.randomUUID();
        UUID wh = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        assertThatThrownBy(() -> Order.create("N", store, wh, List.of(), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Order.create("N", store, wh, List.of(item("0")), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Order.create("N", store, wh, List.of(item("-1")), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Order.create("N", store, wh, List.of(item("1.2345")), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Order.create("N", store, wh, List.of(
                new OrderItem(product, BigDecimal.ONE, "PIECE"), new OrderItem(product, BigDecimal.TEN, "PIECE")),
                null, null, "api", T0)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate");
        assertThatThrownBy(() -> Order.create("N", store, wh,
                List.of(new OrderItem(product, BigDecimal.ONE, " ")), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Order.create("N", null, wh, List.of(item("1")), null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMoreThanMaxItems() {
        List<OrderItem> many = java.util.stream.IntStream.range(0, Order.MAX_ITEMS + 1).mapToObj(i -> item("1")).toList();

        assertThatThrownBy(() -> Order.create("N", UUID.randomUUID(), UUID.randomUUID(), many, null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ saga yollari

    @Test
    void happyPathRecordsEveryTransitionWithActorAndTime() {
        Order o = reserving();
        o.confirm("saga", T0.plusSeconds(2));
        o.startPreparation("operator-1", T0.plusSeconds(3));
        o.markReadyForShipment("operator-1", T0.plusSeconds(4));
        o.markShipped("shipment-service", T0.plusSeconds(5));
        o.markDelivered("shipment-service", T0.plusSeconds(6));

        assertThat(o.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(o.getHistory()).extracting(StatusChange::to).containsExactly(OrderStatus.PENDING,
                OrderStatus.RESERVING_STOCK, OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY_FOR_SHIPMENT, OrderStatus.SHIPPED, OrderStatus.DELIVERED);
        assertThat(o.getHistory()).extracting(StatusChange::actor).containsExactly("api", "saga", "saga",
                "operator-1", "operator-1", "shipment-service", "shipment-service");
        assertThat(o.getUpdatedAt()).isEqualTo(T0.plusSeconds(6));
    }

    @Test
    void historyIsAContinuousChain() {
        Order o = reserving();
        o.confirm("saga", T0);
        o.requestCancellation("customer", "api", T0);
        o.completeCancellation("saga", T0);

        List<StatusChange> h = o.getHistory();
        for (int i = 1; i < h.size(); i++) {
            assertThat(h.get(i).from()).isEqualTo(h.get(i - 1).to());
        }
    }

    @Test
    void reservationFailureEndsInFailedWithReason() {
        Order o = reserving();

        o.failReservation("INSUFFICIENT_STOCK", "product x: requested 5, available 1", "saga", T0);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(o.getFailureReason()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(o.getHistory().get(o.getHistory().size() - 1).reason()).contains("INSUFFICIENT_STOCK", "requested 5");
    }

    @Test
    void invalidTransitionsAreRejectedAndLeaveStateUntouched() {
        Order o = newOrder();

        assertThatThrownBy(() -> o.confirm("saga", T0)).isInstanceOf(InvalidOrderTransitionException.class);
        assertThatThrownBy(() -> o.startPreparation("op", T0)).isInstanceOf(InvalidOrderTransitionException.class);
        assertThatThrownBy(() -> o.markShipped("x", T0)).isInstanceOf(InvalidOrderTransitionException.class);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(o.getHistory()).hasSize(1);
    }

    @Test
    void terminalOrdersCannotMoveAnymore() {
        Order o = reserving();
        o.failReservation("X", null, "saga", T0);

        assertThatThrownBy(() -> o.confirm("saga", T0)).isInstanceOf(InvalidOrderTransitionException.class);
        assertThatThrownBy(() -> o.completeCancellation("saga", T0)).isInstanceOf(InvalidOrderTransitionException.class);
    }

    // ------------------------------------------------------------ iptal

    @Test
    void cancelWhilePendingCompletesImmediately() {
        Order o = newOrder();

        assertThat(o.requestCancellation("changed my mind", "api", T0)).isTrue();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(o.getCancellationReason()).isEqualTo("changed my mind");
    }

    @Test
    void cancelWhileReservingOrConfirmedOrPreparingNeedsCompensation() {
        Order reserving = reserving();
        Order confirmed = reserving();
        confirmed.confirm("saga", T0);
        Order preparing = reserving();
        preparing.confirm("saga", T0);
        preparing.startPreparation("op", T0);

        for (Order o : List.of(reserving, confirmed, preparing)) {
            assertThat(o.requestCancellation("r", "api", T0)).isTrue();
            assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLATION_PENDING);
        }
    }

    @Test
    void cancellationIsIdempotent() {
        Order o = reserving();
        o.requestCancellation("first", "api", T0);
        int historySize = o.getHistory().size();

        assertThat(o.requestCancellation("second", "api", T0)).isFalse();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLATION_PENDING);
        assertThat(o.getCancellationReason()).isEqualTo("first");
        assertThat(o.getHistory()).hasSize(historySize);

        o.completeCancellation("saga", T0);
        assertThat(o.requestCancellation("third", "api", T0)).isFalse();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void cannotCancelOnceShippingStartedOrWhenFailed() {
        Order ready = reserving();
        ready.confirm("saga", T0);
        ready.startPreparation("op", T0);
        ready.markReadyForShipment("op", T0);
        Order shipped = reserving();
        shipped.confirm("saga", T0);
        shipped.startPreparation("op", T0);
        shipped.markReadyForShipment("op", T0);
        shipped.markShipped("sh", T0);
        Order failed = reserving();
        failed.failReservation("X", null, "saga", T0);

        for (Order o : List.of(ready, shipped, failed)) {
            OrderStatus before = o.getStatus();
            assertThatThrownBy(() -> o.requestCancellation("r", "api", T0)).isInstanceOf(OrderNotCancellableException.class);
            assertThat(o.getStatus()).isEqualTo(before);
        }
    }

    @Test
    void failedCompensationEndsInFailed() {
        Order o = reserving();
        o.requestCancellation("r", "api", T0);

        o.failCompensation("COMPENSATION_TIMEOUT", "system:saga-timeout", T0);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(o.getFailureReason()).isEqualTo("COMPENSATION_TIMEOUT");
    }

    // ------------------------------------------------------------ persistence yardimcilari

    @Test
    void unsavedHistoryIsClearedWhenPersisted() {
        Order o = reserving();
        assertThat(o.unsavedHistory()).hasSize(2);

        o.markPersisted(1);
        o.confirm("saga", T0);

        assertThat(o.getVersion()).isEqualTo(1);
        assertThat(o.unsavedHistory()).hasSize(1);
        assertThat(o.getHistory()).hasSize(3);
    }

    // ------------------------------------------------------------ hata kaynakli telafi (sevkiyat)

    @Test
    void compensationAfterFailureEndsInFailedNotCancelled() {
        Order o = reserving();
        o.confirm("saga", T0);

        o.requestCompensation("SHIPMENT_CREATION_FAILED", "saga", T0);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLATION_PENDING);
        assertThat(o.isFailureCompensation()).isTrue();
        assertThat(o.getFailureReason()).isEqualTo("SHIPMENT_CREATION_FAILED");

        o.completeCompensation("saga", T0);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(o.getHistory().get(o.getHistory().size() - 1).reason()).contains("SHIPMENT_CREATION_FAILED");
    }

    @Test
    void userCancellationIsNotAFailureCompensation() {
        Order o = reserving();
        o.confirm("saga", T0);
        o.requestCancellation("changed my mind", "api", T0);

        assertThat(o.isFailureCompensation()).isFalse();
    }

    @Test
    void compensationIsOnlyPossibleBeforeShippingStarts() {
        Order pending = newOrder();
        Order ready = reserving();
        ready.confirm("saga", T0);
        ready.startPreparation("op", T0);
        ready.markReadyForShipment("op", T0);

        assertThatThrownBy(() -> pending.requestCompensation("X", "saga", T0))
                .isInstanceOf(InvalidOrderTransitionException.class);
        assertThatThrownBy(() -> ready.requestCompensation("X", "saga", T0))
                .isInstanceOf(InvalidOrderTransitionException.class);
        assertThat(ready.getStatus()).isEqualTo(OrderStatus.READY_FOR_SHIPMENT);
    }

    @Test
    void userCancelDuringFailureCompensationChangesNothing() {
        Order o = reserving();
        o.confirm("saga", T0);
        o.requestCompensation("SHIPMENT_TIMEOUT", "system:saga-timeout", T0);
        int history = o.getHistory().size();

        assertThat(o.requestCancellation("late user cancel", "api", T0)).isFalse();

        assertThat(o.isFailureCompensation()).isTrue();
        assertThat(o.getHistory()).hasSize(history);
    }

    @Test
    void attachShipmentRecordsTheShipmentWithoutChangingStatus() {
        Order o = reserving();
        o.confirm("saga", T0);
        UUID shipmentId = UUID.randomUUID();

        o.attachShipment(shipmentId, T0.plusSeconds(5));

        assertThat(o.getShipmentId()).isEqualTo(shipmentId);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(o.getUpdatedAt()).isEqualTo(T0.plusSeconds(5));
    }
}
