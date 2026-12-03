package com.smartlogistics.notification.domain.exception;

public class DuplicateSubscriptionException extends RuntimeException {

    public DuplicateSubscriptionException() {
        super("An identical subscription already exists");
    }
}
