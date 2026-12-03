package com.smartlogistics.messaging;

/** Bilinen bir event turunun, tuketicinin desteklemedigi bir surumu geldi. */
public class UnsupportedEventVersionException extends NonRetryableEventException {

    public UnsupportedEventVersionException(String eventType, int version) {
        super("Unsupported version " + version + " for event type " + eventType);
    }
}
