package com.example.imageserver.common;

/** The server cannot accept this request right now (e.g. too many bulk uploads queued); results in 503. */
public class ServiceBusyException extends RuntimeException {

    public ServiceBusyException(String message) {
        super(message);
    }
}
