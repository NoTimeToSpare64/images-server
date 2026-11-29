package com.example.imageserver.common;

public class NotFoundException extends RuntimeException {

    public NotFoundException(String resource, Object id) {
        super(resource + " with id " + id + " does not exist");
    }

    public NotFoundException(String message) {
        super(message);
    }
}
