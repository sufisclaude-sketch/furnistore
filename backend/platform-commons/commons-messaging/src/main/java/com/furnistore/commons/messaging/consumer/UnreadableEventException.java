package com.furnistore.commons.messaging.consumer;

/** A record that is not a FurniStore integration event (headers or body missing or malformed); never retried. */
public class UnreadableEventException extends RuntimeException {

    public UnreadableEventException(String message) {
        super(message);
    }
}
