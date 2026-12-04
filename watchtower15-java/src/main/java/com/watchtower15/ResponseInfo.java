package com.watchtower15;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The status, headers and request id of an answer. */
public final class ResponseInfo {
    private ResponseInfo() {}

    /** The HTTP status. */
    public int statusCode() {
        throw new UnsupportedOperationException();
    }

    /** The headers, names in lower case. */
    public Map<String, List<String>> headers() {
        throw new UnsupportedOperationException();
    }

    /** The request id the API gave, when it did. */
    public Optional<String> requestId() {
        throw new UnsupportedOperationException();
    }

    /** Whether the API replayed an earlier answer for the same idempotency key. */
    public boolean replayed() {
        throw new UnsupportedOperationException();
    }

    /** The rate limit headers. */
    public RateLimit rateLimit() {
        throw new UnsupportedOperationException();
    }
}
