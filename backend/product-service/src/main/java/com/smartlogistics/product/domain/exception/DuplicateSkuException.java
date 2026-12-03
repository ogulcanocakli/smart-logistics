package com.smartlogistics.product.domain.exception;

public class DuplicateSkuException extends RuntimeException {

    public DuplicateSkuException(String sku) {
        super("A product with SKU already exists: " + sku);
    }
}
