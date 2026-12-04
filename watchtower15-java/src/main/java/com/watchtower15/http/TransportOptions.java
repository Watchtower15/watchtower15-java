package com.watchtower15.http;

import java.time.Duration;

/**
 * What one exchange is held to: the timeout of the whole exchange, the connect timeout and the cap
 * on the answer.
 */
public final class TransportOptions {
    /** The cap on an answer: 16 MiB. */
    public static final long DEFAULT_MAX_RESPONSE_BYTES = 16L * 1024 * 1024;

    private final Duration timeout;
    private final Duration connectTimeout;
    private final long maxResponseBytes;

    /** Options with the default cap. */
    public TransportOptions(Duration timeout, Duration connectTimeout) {
        this(timeout, connectTimeout, DEFAULT_MAX_RESPONSE_BYTES);
    }

    /** Options with a cap of the caller's. */
    public TransportOptions(Duration timeout, Duration connectTimeout, long maxResponseBytes) {
        this.timeout = timeout;
        this.connectTimeout = connectTimeout;
        this.maxResponseBytes = maxResponseBytes;
    }

    /** The timeout of the whole exchange, the body included. */
    public Duration timeout() {
        return timeout;
    }

    /** The connect timeout. */
    public Duration connectTimeout() {
        return connectTimeout;
    }

    /** The most bytes of an answer the transport reads. */
    public long maxResponseBytes() {
        return maxResponseBytes;
    }
}
