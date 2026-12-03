package com.smartlogistics.order.domain.exception;

public class DuplicateStoreCodeException extends RuntimeException {

    public DuplicateStoreCodeException(String code) {
        super("A store with code already exists: " + code);
    }
}
