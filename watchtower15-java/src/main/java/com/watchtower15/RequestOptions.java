package com.watchtower15;

import com.watchtower15.errors.ConfigurationException;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** What one call overrides: its idempotency key, its timeouts and its retries. */
public final class RequestOptions {
    private static final RequestOptions NONE = new RequestOptions(new Builder());

    private final @Nullable String idempotencyKey;
    private final @Nullable Duration timeout;
    private final @Nullable Duration connectTimeout;
    private final @Nullable Integer maxRetries;
    private final @Nullable Duration maxRetryWait;

    private RequestOptions(Builder b) {
        this.idempotencyKey = b.idempotencyKey;
        this.timeout = b.timeout;
        this.connectTimeout = b.connectTimeout;
        this.maxRetries = b.maxRetries;
        this.maxRetryWait = b.maxRetryWait;
    }

    /** The options that override nothing. */
    public static RequestOptions none() {
        return NONE;
    }

    /** A new builder. */
    public static Builder builder() {
        return new Builder();
    }

    /** The caller's idempotency key, when given. */
    public @Nullable String idempotencyKey() {
        return idempotencyKey;
    }

    /** The call's timeout, when given. */
    public @Nullable Duration timeout() {
        return timeout;
    }

    /** The call's connect timeout, when given. */
    public @Nullable Duration connectTimeout() {
        return connectTimeout;
    }

    /** The call's retry count, when given. */
    public @Nullable Integer maxRetries() {
        return maxRetries;
    }

    /** The longest the call waits on a <code>Retry-After</code>, when given. */
    public @Nullable Duration maxRetryWait() {
        return maxRetryWait;
    }

    /** Builds a RequestOptions. */
    public static final class Builder {
        private @Nullable String idempotencyKey;
        private @Nullable Duration timeout;
        private @Nullable Duration connectTimeout;
        private @Nullable Integer maxRetries;
        private @Nullable Duration maxRetryWait;

        private Builder() {}

        /** The idempotency key of a write: 1 to 255 visible ASCII characters. */
        public Builder idempotencyKey(String key) {
            if (key.isEmpty() || key.length() > 255) {
                throw new ConfigurationException("idempotencyKey must be 1 to 255 characters");
            }
            for (int i = 0; i < key.length(); i++) {
                char c = key.charAt(i);
                if (c < 0x21 || c > 0x7e) {
                    throw new ConfigurationException(
                            "idempotencyKey must be visible ASCII characters");
                }
            }
            this.idempotencyKey = key;
            return this;
        }

        /** The timeout of this call: above zero and at most 300 seconds. */
        public Builder timeout(Duration timeout) {
            if (timeout.isZero()
                    || timeout.isNegative()
                    || timeout.compareTo(Duration.ofMinutes(5)) > 0) {
                throw new ConfigurationException("timeout must be above 0 and at most 300 seconds");
            }
            this.timeout = timeout;
            return this;
        }

        /** The connect timeout of this call: above zero; the call's timeout bounds it. */
        public Builder connectTimeout(Duration connectTimeout) {
            if (connectTimeout.isZero() || connectTimeout.isNegative()) {
                throw new ConfigurationException("connectTimeout must be above 0");
            }
            this.connectTimeout = connectTimeout;
            return this;
        }

        /** The number of retries of this call: 0 to 10. */
        public Builder maxRetries(int maxRetries) {
            if (maxRetries < 0 || maxRetries > 10) {
                throw new ConfigurationException("maxRetries must be between 0 and 10");
            }
            this.maxRetries = maxRetries;
            return this;
        }

        /** The longest this call waits on a <code>Retry-After</code>. */
        public Builder maxRetryWait(Duration maxRetryWait) {
            if (maxRetryWait.isNegative()) {
                throw new ConfigurationException("maxRetryWait must be 0 or more");
            }
            this.maxRetryWait = maxRetryWait;
            return this;
        }

        /** Builds the options. */
        public RequestOptions build() {
            return new RequestOptions(this);
        }
    }
}
