package com.watchtower15.errors;

import org.jspecify.annotations.Nullable;

/** No answer came. */
public class ApiConnectionException extends ApiException {
    private static final long serialVersionUID = 1L;

    private final boolean sent;
    private final boolean timedOut;
    private final boolean tooLarge;

    /**
     * No answer came: the cause, whether the request was sent, whether the call timed out, whether
     * the answer was too large.
     */
    public ApiConnectionException(
            String message,
            @Nullable Throwable cause,
            boolean sent,
            boolean timedOut,
            boolean tooLarge) {
        super(message, cause, new Details());
        this.sent = sent;
        this.timedOut = timedOut;
        this.tooLarge = tooLarge;
    }

    /** As above, with what the call knew: its operation, or a paged call's partial result. */
    public ApiConnectionException(
            String message,
            @Nullable Throwable cause,
            boolean sent,
            boolean timedOut,
            boolean tooLarge,
            Details details) {
        super(message, cause, details);
        this.sent = sent;
        this.timedOut = timedOut;
        this.tooLarge = tooLarge;
    }

    /** Whether the request was sent. */
    public boolean wasSent() {
        return sent;
    }

    /** Whether the call timed out. */
    public boolean isTimeout() {
        return timedOut;
    }

    /** Whether the answer was larger than the SDK reads. */
    public boolean isResponseTooLarge() {
        return tooLarge;
    }
}
