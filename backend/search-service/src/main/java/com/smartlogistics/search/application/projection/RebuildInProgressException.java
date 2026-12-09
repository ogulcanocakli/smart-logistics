package com.smartlogistics.search.application.projection;

public class RebuildInProgressException extends RuntimeException {

    public RebuildInProgressException() {
        super("An index rebuild is already running");
    }
}
