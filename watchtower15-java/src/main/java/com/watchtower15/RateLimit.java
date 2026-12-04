package com.watchtower15;

import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import org.jspecify.annotations.Nullable;

/** The <code>X-RateLimit-*</code> headers of an answer. */
public final class RateLimit {
    private final long limit;
    private final long remaining;
    private final @Nullable Instant resetsAt;

    /** The three header values; a missing reset is null. */
    public RateLimit(long limit, long remaining, @Nullable Instant resetsAt) {
        this.limit = limit;
        this.remaining = remaining;
        this.resetsAt = resetsAt;
    }

    /** The calls allowed in the window. */
    public OptionalLong limit() {
        return OptionalLong.of(limit);
    }

    /** The calls left in the window. */
    public OptionalLong remaining() {
        return OptionalLong.of(remaining);
    }

    /** When the window resets, when the answer says. */
    public Optional<Instant> resetsAt() {
        return Optional.ofNullable(resetsAt);
    }

    @Override
    public String toString() {
        return "RateLimit{limit="
                + limit
                + ", remaining="
                + remaining
                + ", resetsAt="
                + resetsAt
                + "}";
    }
}
