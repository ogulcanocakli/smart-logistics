package com.smartlogistics.shipment.domain;

import com.smartlogistics.shipment.domain.exception.InvalidShipmentTransitionException;
import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentItem;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.model.StatusChange;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShipmentTest {

    private static final Instant T0 = Instant.parse("2026-12-03T12:00:00Z");

    private static Shipment created() {
        return Shipment.create("SHP-1", UUID.randomUUID(), "ORD-1", UUID.randomUUID(), UUID.randomUUID(), "Kadikoy",
                "Istanbul", List.of(new ShipmentItem(UUID.randomUUID(), new BigDecimal("4"), "PIECE")), "saga", T0);
    }

    private static Shipment ready() {
        Shipment s = created();
        s.markReady("saga", T0.plusSeconds(1));
        return s;
    }

    private static Shipment dispatched() {
        Shipment s = ready();
        s.dispatch("Carrier A", "34 ABC 123", "Ali", 3, "api", T0.plusSeconds(2));
        return s;
    }

    @Test
    void newShipmentIsCreatedWithInitialHistory() {
        Shipment s = created();

        assertThat(s.getStatus()).isEqualTo(ShipmentStatus.CREATED);
        assertThat(s.getHistory()).hasSize(1);
        assertThat(s.getHistory().get(0).from()).isNull();
        assertThat(s.getHistory().get(0).actor()).isEqualTo("saga");
        assertThat(s.totalQuantity()).isEqualByComparingTo("4");
        assertThat(s.getCarrier()).isNull();
    }

    @Test
    void rejectsShipmentsWithoutItemsOrWithInvalidItems() {
        UUID order = UUID.randomUUID();
        UUID wh = UUID.randomUUID();
        assertThatThrownBy(() -> Shipment.create("S", order, "O", wh, null, null, null, List.of(), "x", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Shipment.create("S", order, "O", wh, null, null, null,
                List.of(new ShipmentItem(UUID.randomUUID(), BigDecimal.ZERO, "PIECE")), "x", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Shipment.create("S", null, "O", wh, null, null, null,
                List.of(new ShipmentItem(UUID.randomUUID(), BigDecimal.ONE, "PIECE")), "x", T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fullLifecycleRecordsEveryTransition() {
        Shipment s = dispatched();
        s.deliver("Store Manager", "api", T0.plusSeconds(3));

        assertThat(s.getStatus()).isEqualTo(ShipmentStatus.DELIVERED);
        assertThat(s.getHistory()).extracting(StatusChange::to).containsExactly(ShipmentStatus.CREATED,
                ShipmentStatus.READY, ShipmentStatus.DISPATCHED, ShipmentStatus.DELIVERED);
        assertThat(s.getCarrier()).isEqualTo("Carrier A");
        assertThat(s.getVehiclePlate()).isEqualTo("34 ABC 123");
        assertThat(s.getPackageCount()).isEqualTo(3);
        assertThat(s.getDispatchedAt()).isEqualTo(T0.plusSeconds(2));
        assertThat(s.getDeliveredAt()).isEqualTo(T0.plusSeconds(3));
        assertThat(s.getReceivedBy()).isEqualTo("Store Manager");
    }

    @Test
    void cannotDispatchBeforeTheOrderIsPrepared() {
        Shipment s = created();

        assertThatThrownBy(() -> s.dispatch("C", "P", null, null, "api", T0))
                .isInstanceOf(InvalidShipmentTransitionException.class)
                .hasMessageContaining("has not been prepared");
        assertThat(s.getStatus()).isEqualTo(ShipmentStatus.CREATED);
        assertThat(s.getCarrier()).as("a rejected dispatch must not leave data behind").isNull();
        assertThat(s.getDispatchedAt()).isNull();
    }

    @Test
    void cannotDeliverBeforeDispatchOrSkipSteps() {
        assertThatThrownBy(() -> ready().deliver("x", "api", T0)).isInstanceOf(InvalidShipmentTransitionException.class);
        assertThatThrownBy(() -> created().deliver("x", "api", T0)).isInstanceOf(InvalidShipmentTransitionException.class);
    }

    @Test
    void dispatchAndDeliveryValidateTheirInput() {
        assertThatThrownBy(() -> ready().dispatch(" ", "P", null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ready().dispatch("C", "", null, null, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ready().dispatch("C", "P", null, 0, "api", T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dispatched().deliver(" ", "api", T0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failedDispatchValidationKeepsTheShipmentReady() {
        Shipment s = ready();

        assertThatThrownBy(() -> s.dispatch("C", " ", null, null, "api", T0)).isInstanceOf(IllegalArgumentException.class);

        assertThat(s.getStatus()).isEqualTo(ShipmentStatus.READY);
        assertThat(s.getHistory()).hasSize(2);
    }

    @Test
    void cancellationIsPossibleOnlyBeforeDispatch() {
        Shipment fromCreated = created();
        fromCreated.cancel("order cancelled", "saga", T0);
        Shipment fromReady = ready();
        fromReady.cancel(null, "saga", T0);

        assertThat(fromCreated.getStatus()).isEqualTo(ShipmentStatus.CANCELLED);
        assertThat(fromCreated.getCancellationReason()).isEqualTo("order cancelled");
        assertThat(fromReady.getStatus()).isEqualTo(ShipmentStatus.CANCELLED);
        assertThat(fromReady.getCancellationReason()).isNull();
        assertThatThrownBy(() -> dispatched().cancel("x", "saga", T0)).isInstanceOf(InvalidShipmentTransitionException.class);
        assertThatThrownBy(() -> fromCreated.markReady("a", T0)).isInstanceOf(InvalidShipmentTransitionException.class);
    }

    @Test
    void historyIsAContinuousChainAndUnsavedIsTracked() {
        Shipment s = dispatched();
        assertThat(s.unsavedHistory()).hasSize(3);
        s.markPersisted(2);
        s.deliver("x", "api", T0);

        assertThat(s.unsavedHistory()).hasSize(1);
        assertThat(s.getVersion()).isEqualTo(2);
        List<StatusChange> h = s.getHistory();
        for (int i = 1; i < h.size(); i++) {
            assertThat(h.get(i).from()).isEqualTo(h.get(i - 1).to());
        }
    }
}
