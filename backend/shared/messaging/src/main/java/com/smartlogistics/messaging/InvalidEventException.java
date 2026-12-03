package com.smartlogistics.messaging;

/** Mesaj ayristirilamadi veya zorunlu envelope alanlari eksik (poison message). */
public class InvalidEventException extends NonRetryableEventException {

    public InvalidEventException(String message) {
        super(message);
    }

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
