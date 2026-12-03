package com.smartlogistics.order.domain.model;

public enum SagaStatus {
    RUNNING, COMPENSATING, COMPLETED, CANCELLED, FAILED;

    public boolean isFinished() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }
}
