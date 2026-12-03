package com.smartlogistics.order.domain;

import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStatus;
import com.smartlogistics.order.domain.model.SagaStep;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SagaInstanceTest {

    private static final Instant T0 = Instant.parse("2026-12-03T12:00:00Z");

    private SagaInstance started() {
        return SagaInstance.start(UUID.randomUUID(), T0.plusSeconds(120), T0);
    }

    @Test
    void startsRunningAtStockReservationWithDeadline() {
        SagaInstance s = started();

        assertThat(s.getStep()).isEqualTo(SagaStep.STOCK_RESERVATION);
        assertThat(s.getStatus()).isEqualTo(SagaStatus.RUNNING);
        assertThat(s.getDeadlineAt()).isEqualTo(T0.plusSeconds(120));
    }

    @Test
    void isOverdueOnlyAfterDeadlineAndWhileUnfinished() {
        SagaInstance s = started();

        assertThat(s.isOverdue(T0.plusSeconds(119))).isFalse();
        assertThat(s.isOverdue(T0.plusSeconds(121))).isTrue();

        s.reservationConfirmed(T0.plusSeconds(200), T0.plusSeconds(10));
        assertThat(s.isOverdue(T0.plusSeconds(199))).isFalse();
        assertThat(s.isOverdue(T0.plusSeconds(201))).as("shipment planning has its own deadline").isTrue();

        s.shipmentCreated(T0.plusSeconds(20));
        assertThat(s.isOverdue(T0.plusSeconds(999))).as("no deadline once fulfilling").isFalse();
    }

    @Test
    void reservationMovesToShipmentPlanningWithANewDeadline() {
        SagaInstance s = started();

        s.reservationConfirmed(T0.plusSeconds(240), T0.plusSeconds(1));

        assertThat(s.getStep()).isEqualTo(SagaStep.SHIPMENT_CREATION);
        assertThat(s.getStatus()).isEqualTo(SagaStatus.RUNNING);
        assertThat(s.getDeadlineAt()).isEqualTo(T0.plusSeconds(240));
    }

    @Test
    void plannedShipmentMovesToFulfillmentAndDeliveryCompletesTheSaga() {
        SagaInstance s = started();
        s.reservationConfirmed(T0.plusSeconds(240), T0.plusSeconds(1));

        s.shipmentCreated(T0.plusSeconds(2));
        assertThat(s.getStep()).isEqualTo(SagaStep.FULFILLMENT);
        assertThat(s.getStatus()).isEqualTo(SagaStatus.RUNNING);
        assertThat(s.getDeadlineAt()).isNull();

        s.completed(T0.plusSeconds(3));
        assertThat(s.getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(s.getStatus().isFinished()).isTrue();
    }

    @Test
    void compensationGetsItsOwnDeadlineAndFinishesCancelledOrFailed() {
        SagaInstance cancelled = started();
        cancelled.compensating(T0.plusSeconds(300), T0.plusSeconds(1));
        assertThat(cancelled.getStep()).isEqualTo(SagaStep.COMPENSATION);
        assertThat(cancelled.getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(cancelled.isOverdue(T0.plusSeconds(301))).isTrue();

        cancelled.cancelled(T0.plusSeconds(2));
        assertThat(cancelled.getStatus()).isEqualTo(SagaStatus.CANCELLED);
        assertThat(cancelled.getStatus().isFinished()).isTrue();
        assertThat(cancelled.getDeadlineAt()).isNull();

        SagaInstance failed = started();
        failed.compensating(T0.plusSeconds(300), T0);
        failed.failed(T0.plusSeconds(400));
        assertThat(failed.getStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(failed.isOverdue(T0.plusSeconds(999))).isFalse();
    }

    @Test
    void reservationFailureFinishesTheSaga() {
        SagaInstance s = started();

        s.reservationFailed(T0.plusSeconds(1));

        assertThat(s.getStatus()).isEqualTo(SagaStatus.FAILED);
        assertThat(s.getDeadlineAt()).isNull();
    }
}
