package com.watchtower15;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * The status, headers and request id of an answer: the same on a success, on a thrown ApiException
 * and on an ingest result.
 */
public final class ResponseInfo {
    private final int statusCode;
    private final Map<String, List<String>> headers;
    private final @Nullable String requestId;
    private final @Nullable String operation;
    private final boolean replayed;
    private final @Nullable RateLimit rateLimit;

    /** An answer's facts; header names are lower-cased. */
    public ResponseInfo(
            int statusCode,
            Map<String, List<String>> headers,
            @Nullable String requestId,
            @Nullable String operation,
            boolean replayed,
            @Nullable RateLimit rateLimit) {
        this.statusCode = statusCode;
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach(
                (k, v) -> copy.put(k.toLowerCase(Locale.ROOT), List.copyOf(new ArrayList<>(v))));
        this.headers = java.util.Collections.unmodifiableMap(copy);
        this.requestId = requestId;
        this.operation = operation;
        this.replayed = replayed;
        this.rateLimit = rateLimit;
    }

    /** The HTTP status. */
    public int statusCode() {
        return statusCode;
    }

    /** The headers, names in lower case. */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /** The request id the API gave, when it did. */
    public Optional<String> requestId() {
        return Optional.ofNullable(requestId);
    }

    /** The operation id of the call, when there is one. */
    public Optional<String> operation() {
        return Optional.ofNullable(operation);
    }

    /** Whether the API replayed an earlier answer for the same idempotency key. */
    public boolean replayed() {
        return replayed;
    }

    /** The rate limit headers, when the answer carried them. */
    public Optional<RateLimit> rateLimit() {
        return Optional.ofNullable(rateLimit);
    }

    /** A copy with the request id the problem document gave, when no header carried one. */
    public ResponseInfo withRequestId(String id) {
        return new ResponseInfo(statusCode, headers, id, operation, replayed, rateLimit);
    }

    @Override
    public String toString() {
        return "ResponseInfo{status="
                + statusCode
                + ", requestId="
                + requestId
                + ", operation="
                + operation
                + ", replayed="
                + replayed
                + "}";
    }
}
