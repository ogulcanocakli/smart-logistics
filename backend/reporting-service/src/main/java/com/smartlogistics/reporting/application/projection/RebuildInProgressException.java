package com.smartlogistics.reporting.application.projection;

public class RebuildInProgressException extends RuntimeException {

    public RebuildInProgressException() {
        super("A read model rebuild is already running");
    }
}
