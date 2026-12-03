package com.furnistore.commons.security.access;

/** The permission source could not be reached; requests are refused (503) rather than guessed. */
public class AccessSnapshotUnavailableException extends RuntimeException {

    public AccessSnapshotUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public AccessSnapshotUnavailableException(String message) {
        super(message);
    }
}
