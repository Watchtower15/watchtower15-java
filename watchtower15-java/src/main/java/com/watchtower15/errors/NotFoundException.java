package com.watchtower15.errors;

/** Nothing is there (404). */
public class NotFoundException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public NotFoundException(String message) {
        super(message);
    }
}
