package com.watchtower15.errors;

/** The payload is too large (413). */
public class PayloadTooLargeException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public PayloadTooLargeException(String message) {
        super(message);
    }
}
