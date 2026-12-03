package com.smartlogistics.notification.domain.exception;

import java.util.UUID;

import com.smartlogistics.notification.domain.model.NotificationStatus;

public class NotificationNotRetryableException extends RuntimeException {

    public NotificationNotRetryableException(UUID id, NotificationStatus status) {
        super("Notification " + id + " is " + status + "; only FAILED notifications can be retried");
    }
}
