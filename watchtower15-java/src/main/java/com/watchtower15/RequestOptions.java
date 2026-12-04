package com.watchtower15;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** What one call overrides: its idempotency key, its timeout and its retries. */
public final class RequestOptions {
    private RequestOptions() {}

    /** The options that override nothing. */
    public static RequestOptions none() {
        throw new UnsupportedOperationException();
    }

    /** A new builder. */
    public static Builder builder() {
        throw new UnsupportedOperationException();
    }

    /** The caller's idempotency key, when given. */
    public @Nullable String idempotencyKey() {
        throw new UnsupportedOperationException();
    }

    /** The call's timeout, when given. */
    public @Nullable Duration timeout() {
        throw new UnsupportedOperationException();
    }

    /** The call's retry count, when given. */
    public @Nullable Integer maxRetries() {
        throw new UnsupportedOperationException();
    }

    /** Builds a RequestOptions. */
    public static final class Builder {
        private Builder() {}

        /** The idempotency key of a write: 1 to 255 visible ASCII characters. */
        public Builder idempotencyKey(String key) {
            throw new UnsupportedOperationException();
        }

        /** The timeout of this call. */
        public Builder timeout(Duration timeout) {
            throw new UnsupportedOperationException();
        }

        /** The number of retries of this call. */
        public Builder maxRetries(int maxRetries) {
            throw new UnsupportedOperationException();
        }

        /** Builds the options. */
        public RequestOptions build() {
            throw new UnsupportedOperationException();
        }
    }
}
