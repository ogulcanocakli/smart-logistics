package com.smartlogistics.warehouse.domain.exception;

public class DuplicateLocationCodeException extends RuntimeException {

    public DuplicateLocationCodeException(String code) {
        super("A location with code already exists in this warehouse: " + code);
    }
}
