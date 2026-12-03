package com.smartlogistics.product.domain.exception;

public class DuplicateCategoryException extends RuntimeException {

    public DuplicateCategoryException(String name) {
        super("A category with name already exists: " + name);
    }
}
