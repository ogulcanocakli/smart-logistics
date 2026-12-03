package com.smartlogistics.messaging;

/** Tekrar denemenin anlamsiz oldugu event hatasi: dogrudan dead-letter topic'ine gider. */
public class NonRetryableEventException extends RuntimeException {

    public NonRetryableEventException(String message) {
        super(message);
    }

    public NonRetryableEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
