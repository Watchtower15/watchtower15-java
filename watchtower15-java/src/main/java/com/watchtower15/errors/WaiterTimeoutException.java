package com.watchtower15.errors;

import com.watchtower15.api.models.ScansView;

/** A waiter ran out of time. */
public class WaiterTimeoutException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public WaiterTimeoutException(String message) {
        super(message);
    }

    /** The scan as the last poll read it. */
    public ScansView scan() {
        throw new UnsupportedOperationException();
    }
}
