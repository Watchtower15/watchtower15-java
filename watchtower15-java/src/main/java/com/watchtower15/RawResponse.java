package com.watchtower15;

/**
 * An answer with its status, headers and request id.
 *
 * @param <T> the type of the answer's body
 */
public final class RawResponse<T> {
    private RawResponse() {}

    /** The decoded body. */
    public T body() {
        throw new UnsupportedOperationException();
    }

    /** The status, headers and request id. */
    public ResponseInfo info() {
        throw new UnsupportedOperationException();
    }
}
