package com.watchtower15.errors;

/** The day's calls are used. */
public class DailyLimitException extends RateLimitException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public DailyLimitException(String message, Details details) {
        super(message, details);
    }
}
