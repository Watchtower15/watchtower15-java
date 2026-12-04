package com.watchtower15.errors;

/** The API is unavailable (503). */
public class ServiceUnavailableException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public ServiceUnavailableException(String message, Details details) {
        super(message, details);
    }
}
