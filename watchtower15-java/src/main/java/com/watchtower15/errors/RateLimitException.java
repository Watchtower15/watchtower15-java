package com.watchtower15.errors;

import java.time.Instant;
import java.util.Optional;

/** Too many calls (429). */
public class RateLimitException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public RateLimitException(String message) {
        super(message);
    }

    /** When calls may resume. */
    public Optional<Instant> resumesAt() {
        throw new UnsupportedOperationException();
    }
}
