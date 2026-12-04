package com.watchtower15.errors;

import org.jspecify.annotations.Nullable;

/** The base of everything the SDK throws. */
public class WatchTower15Exception extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public WatchTower15Exception(String message) {
        super(message);
    }

    /** An exception with a message and a cause. */
    public WatchTower15Exception(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
