package com.watchtower15.errors;

/** The API failed (5xx). */
public class ServerException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public ServerException(String message, Details details) {
        super(message, details);
    }
}
