package com.watchtower15.errors;

/** The API is unavailable (503). */
public class ServiceUnavailableException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public ServiceUnavailableException(String message) {
        super(message);
    }
}
