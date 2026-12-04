package com.watchtower15.errors;

/** The log volume is stopped until the next window. */
public class LogVolumeLimitException extends RateLimitException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public LogVolumeLimitException(String message, Details details) {
        super(message, details);
    }
}
