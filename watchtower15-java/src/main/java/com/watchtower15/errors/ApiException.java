package com.watchtower15.errors;

import com.watchtower15.JsonObject;
import com.watchtower15.ResponseInfo;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;

/** The API answered with an error, or no answer came. */
public class ApiException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final @Nullable String errorCode;
    private final @Nullable String detail;
    private final @Nullable String requestId;
    private final long retryAfterMillis;
    private final LinkedHashMap<String, ArrayList<String>> headers;
    private final @Nullable String operation;
    private final transient @Nullable JsonObject problem;
    private final transient @Nullable ResponseInfo responseInfo;
    private transient @Nullable Object partialResult;

    /** An exception with a message and no details. */
    public ApiException(String message) {
        this(message, Details.NONE);
    }

    /** An exception with a message and what the answer carried. */
    public ApiException(String message, Details details) {
        this(message, null, details);
    }

    /** An exception with a message, a cause and what the answer carried. */
    public ApiException(String message, @Nullable Throwable cause, Details details) {
        super(message, cause);
        this.statusCode = details.statusCode;
        this.errorCode = details.errorCode;
        this.detail = details.detail;
        this.requestId = details.requestId;
        this.retryAfterMillis = details.retryAfter == null ? -1 : details.retryAfter.toMillis();
        this.headers = new LinkedHashMap<>();
        details.headers.forEach((k, v) -> this.headers.put(k, new ArrayList<>(v)));
        this.operation = details.operation;
        this.problem = details.problem;
        this.responseInfo = details.responseInfo;
        this.partialResult = details.partialResult;
    }

    /** The HTTP status, when an answer came. */
    public OptionalInt statusCode() {
        return statusCode < 0 ? OptionalInt.empty() : OptionalInt.of(statusCode);
    }

    /** The error code the API gave. */
    public Optional<String> errorCode() {
        return Optional.ofNullable(errorCode);
    }

    /** The detail the API gave. */
    public Optional<String> detail() {
        return Optional.ofNullable(detail);
    }

    /** The request id the API gave. */
    public Optional<String> requestId() {
        return Optional.ofNullable(requestId);
    }

    /** How long the API asked to wait. */
    public Optional<Duration> retryAfter() {
        return retryAfterMillis < 0
                ? Optional.empty()
                : Optional.of(Duration.ofMillis(retryAfterMillis));
    }

    /** The headers of the answer, names in lower case. */
    public Map<String, List<String>> headers() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((k, v) -> copy.put(k, List.copyOf(v)));
        return java.util.Collections.unmodifiableMap(copy);
    }

    /** The problem document or envelope of the answer. */
    public Optional<JsonObject> problem() {
        return Optional.ofNullable(problem);
    }

    /** The operation id of the call. */
    public Optional<String> operation() {
        return Optional.ofNullable(operation);
    }

    /** What a paged or chunked call had read or sent before it failed. */
    public Optional<Object> partialResult() {
        return Optional.ofNullable(partialResult);
    }

    /** Attaches what the call had done before it failed; the SDK calls it once, then rethrows. */
    public ApiException withPartialResult(@Nullable Object result) {
        this.partialResult = result;
        return this;
    }

    /** The status, headers and request id of the answer. */
    public Optional<ResponseInfo> responseInfo() {
        return Optional.ofNullable(responseInfo);
    }

    /** What an answer carried, for an exception to keep. */
    public static final class Details {
        static final Details NONE = new Details();

        int statusCode = -1;
        @Nullable String errorCode;
        @Nullable String detail;
        @Nullable String requestId;
        @Nullable Duration retryAfter;
        Map<String, List<String>> headers = Map.of();
        @Nullable String operation;
        @Nullable JsonObject problem;
        @Nullable ResponseInfo responseInfo;
        @Nullable Object partialResult;
        @Nullable String cfRay;
        @Nullable String contentType;

        /** Details with nothing in them. */
        public Details() {}

        /** The HTTP status. */
        public Details statusCode(int v) {
            this.statusCode = v;
            return this;
        }

        /** The error code. */
        public Details errorCode(@Nullable String v) {
            this.errorCode = v;
            return this;
        }

        /** The detail text. */
        public Details detail(@Nullable String v) {
            this.detail = v;
            return this;
        }

        /** The request id. */
        public Details requestId(@Nullable String v) {
            this.requestId = v;
            return this;
        }

        /** The wait the API asked for. */
        public Details retryAfter(@Nullable Duration v) {
            this.retryAfter = v;
            return this;
        }

        /** The headers. */
        public Details headers(Map<String, List<String>> v) {
            this.headers = v;
            return this;
        }

        /** The operation id. */
        public Details operation(@Nullable String v) {
            this.operation = v;
            return this;
        }

        /** The problem document or envelope. */
        public Details problem(@Nullable JsonObject v) {
            this.problem = v;
            return this;
        }

        /** The answer's status, headers and request id. */
        public Details responseInfo(@Nullable ResponseInfo v) {
            this.responseInfo = v;
            return this;
        }

        /** What a paged call had read. */
        public Details partialResult(@Nullable Object v) {
            this.partialResult = v;
            return this;
        }

        /** The Cloudflare ray id. */
        public Details cfRay(@Nullable String v) {
            this.cfRay = v;
            return this;
        }

        /** The content type of the answer. */
        public Details contentType(@Nullable String v) {
            this.contentType = v;
            return this;
        }
    }
}
