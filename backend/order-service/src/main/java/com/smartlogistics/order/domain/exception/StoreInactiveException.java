package com.smartlogistics.order.domain.exception;

import java.util.UUID;

public class StoreInactiveException extends RuntimeException {

    public StoreInactiveException(UUID id) {
        super("Store is not active: " + id);
    }
}
