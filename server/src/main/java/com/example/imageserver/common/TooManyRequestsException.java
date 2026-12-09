package com.example.imageserver.common;

/** The client sent too many requests of this kind in a short time; results in 429. */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
