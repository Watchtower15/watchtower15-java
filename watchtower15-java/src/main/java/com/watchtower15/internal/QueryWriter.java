package com.watchtower15.internal;

import org.jspecify.annotations.Nullable;

/** Collects the query pairs of a call; the runner encodes them. */
public interface QueryWriter {
    /**
     * Adds a pair: a String, Boolean, Long, Double, Instant, open enum or List of these; null is
     * left out.
     */
    void put(String name, @Nullable Object value);
}
