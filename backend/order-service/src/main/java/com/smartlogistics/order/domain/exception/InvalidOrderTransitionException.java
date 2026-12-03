package com.smartlogistics.order.domain.exception;

import com.smartlogistics.order.domain.model.OrderStatus;

import java.util.UUID;

public class InvalidOrderTransitionException extends RuntimeException {

    private final OrderStatus from;
    private final OrderStatus to;

    public InvalidOrderTransitionException(UUID orderId, OrderStatus from, OrderStatus to) {
        super("Order " + orderId + " cannot move from " + from + " to " + to);
        this.from = from;
        this.to = to;
    }

    public OrderStatus getFrom() { return from; }
    public OrderStatus getTo() { return to; }
}
