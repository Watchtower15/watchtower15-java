package com.watchtower15.errors;

/** The key is missing or not valid (401). */
public class AuthenticationException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public AuthenticationException(String message, Details details) {
        super(message, details);
    }
}
