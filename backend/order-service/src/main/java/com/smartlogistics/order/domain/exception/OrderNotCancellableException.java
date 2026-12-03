package com.smartlogistics.order.domain.exception;

import com.smartlogistics.order.domain.model.OrderStatus;

import java.util.UUID;

public class OrderNotCancellableException extends RuntimeException {

    private final OrderStatus status;

    public OrderNotCancellableException(UUID orderId, OrderStatus status) {
        super("Order " + orderId + " cannot be cancelled in status " + status
                + (status == OrderStatus.FAILED ? "" : " (a return process is required once shipping has started)"));
        this.status = status;
    }

    public OrderStatus getStatus() { return status; }
}
