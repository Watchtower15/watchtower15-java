package com.watchtower15.errors;

import com.watchtower15.ResponseInfo;
import com.watchtower15.api.models.ScansView;
import org.jspecify.annotations.Nullable;

/** A waiter ran out of time. */
public class WaiterTimeoutException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    private final transient @Nullable ScansView scan;
    private final transient @Nullable ResponseInfo responseInfo;

    /** A timeout carrying the scan as the last poll read it, when a poll answered. */
    public WaiterTimeoutException(String message, @Nullable ScansView scan) {
        this(message, scan, null);
    }

    /** As above, with the last poll's status, headers and request id. */
    public WaiterTimeoutException(
            String message, @Nullable ScansView scan, @Nullable ResponseInfo responseInfo) {
        super(message);
        this.scan = scan;
        this.responseInfo = responseInfo;
    }

    /** The last poll's status, headers and request id, when a poll answered. */
    public java.util.Optional<ResponseInfo> lastResponse() {
        return java.util.Optional.ofNullable(responseInfo);
    }

    /** The scan as the last poll read it, when one did. */
    public java.util.Optional<ScansView> scan() {
        return java.util.Optional.ofNullable(scan);
    }
}
