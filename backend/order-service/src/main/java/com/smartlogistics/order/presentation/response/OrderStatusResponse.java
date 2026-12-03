package com.smartlogistics.order.presentation.response;

import com.smartlogistics.order.application.service.OrderProcess;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStatus;
import com.smartlogistics.order.domain.model.SagaStep;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Siparisin surec durumu: siparis durumu, saga adimi ve tam gecis gecmisi. */
public record OrderStatusResponse(UUID orderId, String orderNumber, OrderStatus status, boolean terminal,
                                  Set<OrderStatus> allowedNext, String failureReason, String cancellationReason,
                                  Saga saga, List<Change> history) {

    public record Saga(SagaStep step, SagaStatus status, Instant startedAt, Instant updatedAt, Instant deadlineAt) {

        static Saga from(SagaInstance s) {
            return s == null ? null : new Saga(s.getStep(), s.getStatus(), s.getStartedAt(), s.getUpdatedAt(),
                    s.getDeadlineAt());
        }
    }

    public record Change(OrderStatus from, OrderStatus to, String actor, String reason, Instant at) {
    }

    public static OrderStatusResponse from(OrderProcess p) {
        var o = p.order();
        return new OrderStatusResponse(o.getId(), o.getOrderNumber(), o.getStatus(), o.getStatus().isTerminal(),
                o.getStatus().allowedNext(), o.getFailureReason(), o.getCancellationReason(), Saga.from(p.saga()),
                o.getHistory().stream().map(c -> new Change(c.from(), c.to(), c.actor(), c.reason(), c.occurredAt()))
                        .toList());
    }
}
