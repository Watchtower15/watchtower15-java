package com.watchtower15.errors;

/** No answer came. */
public class ApiConnectionException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public ApiConnectionException(String message) {
        super(message);
    }

    /** Whether the request was sent. */
    public boolean wasSent() {
        throw new UnsupportedOperationException();
    }

    /** Whether the call timed out. */
    public boolean isTimeout() {
        throw new UnsupportedOperationException();
    }

    /** Whether the answer was larger than the SDK reads. */
    public boolean isResponseTooLarge() {
        throw new UnsupportedOperationException();
    }
}
