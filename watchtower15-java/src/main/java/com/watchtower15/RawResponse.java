package com.watchtower15;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * An answer with its status, headers and request id: what <code>withRawResponse()</code> returns.
 *
 * @param <T> the type of the answer's body; <code>Void</code> for an operation with no content
 */
public final class RawResponse<T> {
    private final @Nullable T value;
    private final ResponseInfo info;

    private RawResponse(@Nullable T value, ResponseInfo info) {
        this.value = value;
        this.info = info;
    }

    /** An answer with a decoded body; the SDK makes these. */
    public static <T> RawResponse<T> of(T value, ResponseInfo info) {
        return new RawResponse<>(value, info);
    }

    /** An answer with no content; the SDK makes these. */
    public static RawResponse<Void> empty(ResponseInfo info) {
        return new RawResponse<>(null, info);
    }

    /** The decoded body; <code>null</code> for a <code>RawResponse&lt;Void&gt;</code>. */
    @SuppressWarnings("NullAway")
    public T parse() {
        return value;
    }

    /** The status, headers, request id, rate limit and replay flag, as one value. */
    public ResponseInfo info() {
        return info;
    }

    /** The HTTP status. */
    public int statusCode() {
        return info.statusCode();
    }

    /** The headers, names lower-cased. */
    public Map<String, List<String>> headers() {
        return info.headers();
    }

    /** The request id. */
    public Optional<String> requestId() {
        return info.requestId();
    }

    /** The rate limit the answer reported. */
    public Optional<RateLimit> rateLimit() {
        return info.rateLimit();
    }

    /** Whether the answer is a replay of an earlier keyed call. */
    public boolean replayed() {
        return info.replayed();
    }

    /** The operation id. */
    public Optional<String> operation() {
        return info.operation();
    }

    @Override
    public String toString() {
        return "RawResponse{" + info + "}";
    }
}
