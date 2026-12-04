package com.watchtower15.errors;

import com.watchtower15.api.models.ScansView;
import org.jspecify.annotations.Nullable;

/** A waiter ran out of time. */
public class WaiterTimeoutException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    private final transient @Nullable ScansView scan;

    /** A timeout carrying the scan as the last poll read it, when a poll answered. */
    public WaiterTimeoutException(String message, @Nullable ScansView scan) {
        super(message);
        this.scan = scan;
    }

    /** The scan as the last poll read it, when one did. */
    public java.util.Optional<ScansView> scan() {
        return java.util.Optional.ofNullable(scan);
    }
}
