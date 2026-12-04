package com.watchtower15.errors;

/** Nothing is there (404). */
public class NotFoundException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public NotFoundException(String message, Details details) {
        super(message, details);
    }
}
