package com.smartlogistics.warehouse.domain.exception;

public class DuplicateWarehouseCodeException extends RuntimeException {

    public DuplicateWarehouseCodeException(String code) {
        super("A warehouse with code already exists: " + code);
    }
}
