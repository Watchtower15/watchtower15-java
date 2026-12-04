package com.watchtower15.errors;

import java.util.OptionalLong;

/** A plan limit is reached. */
public class LimitReachedException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public LimitReachedException(String message) {
        super(message);
    }

    /** The limit. */
    public OptionalLong limit() {
        throw new UnsupportedOperationException();
    }

    /** What is used. */
    public OptionalLong used() {
        throw new UnsupportedOperationException();
    }
}
