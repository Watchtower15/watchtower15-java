package com.watchtower15.errors;

import com.watchtower15.JsonObject;
import com.watchtower15.ResponseInfo;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;

/** The API answered with an error, or no answer came. */
public class ApiException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public ApiException(String message) {
        super(message);
    }

    /** An exception with a message and a cause. */
    public ApiException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /** The HTTP status, when an answer came. */
    public OptionalInt statusCode() {
        throw new UnsupportedOperationException();
    }

    /** The error code the API gave. */
    public Optional<String> errorCode() {
        throw new UnsupportedOperationException();
    }

    /** The detail the API gave. */
    public Optional<String> detail() {
        throw new UnsupportedOperationException();
    }

    /** The request id the API gave. */
    public Optional<String> requestId() {
        throw new UnsupportedOperationException();
    }

    /** How long the API asked to wait. */
    public Optional<Duration> retryAfter() {
        throw new UnsupportedOperationException();
    }

    /** The headers of the answer. */
    public Map<String, List<String>> headers() {
        throw new UnsupportedOperationException();
    }

    /** The problem document of the answer. */
    public Optional<JsonObject> problem() {
        throw new UnsupportedOperationException();
    }

    /** The operation id of the call. */
    public Optional<String> operation() {
        throw new UnsupportedOperationException();
    }

    /** What a paged call had read before it failed. */
    public Optional<Object> partialResult() {
        throw new UnsupportedOperationException();
    }

    /** The status, headers and request id of the answer. */
    public Optional<ResponseInfo> responseInfo() {
        throw new UnsupportedOperationException();
    }
}
