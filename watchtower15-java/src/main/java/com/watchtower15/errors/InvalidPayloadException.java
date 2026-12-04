package com.watchtower15.errors;

/** A refusal before sending: a payload the SDK cannot send. */
public class InvalidPayloadException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public InvalidPayloadException(String message) {
        super(message);
    }
}
