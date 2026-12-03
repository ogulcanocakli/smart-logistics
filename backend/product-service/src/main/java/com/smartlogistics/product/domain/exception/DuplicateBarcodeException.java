package com.smartlogistics.product.domain.exception;

public class DuplicateBarcodeException extends RuntimeException {

    public DuplicateBarcodeException(String barcode) {
        super("A product with barcode already exists: " + barcode);
    }
}
