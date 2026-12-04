package com.watchtower15.errors;

/** The day's calls are used. */
public class DailyLimitException extends RateLimitException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public DailyLimitException(String message) {
        super(message);
    }
}
