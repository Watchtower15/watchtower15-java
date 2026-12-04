package com.watchtower15;

import java.time.Instant;
import java.util.OptionalLong;

/** The rate limit headers of an answer. */
public final class RateLimit {
    private RateLimit() {}

    /** The calls allowed in the window, when the answer says. */
    public OptionalLong limit() {
        throw new UnsupportedOperationException();
    }

    /** The calls left in the window, when the answer says. */
    public OptionalLong remaining() {
        throw new UnsupportedOperationException();
    }

    /** When the window resets, when the answer says. */
    public java.util.Optional<Instant> resetsAt() {
        throw new UnsupportedOperationException();
    }
}
