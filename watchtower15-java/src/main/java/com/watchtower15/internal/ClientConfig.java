package com.watchtower15.internal;

import com.watchtower15.SdkClock;
import com.watchtower15.http.HttpTransport;
import java.time.Duration;

/**
 * What a client was built with, checked: its credentials, URLs, bounds, clock and <code>User-Agent
 * </code>.
 */
public final class ClientConfig {
    private final Credentials credentials;
    private final String apiUrl;
    private final String ingestUrl;
    private final Duration timeout;
    private final Duration connectTimeout;
    private final int maxRetries;
    private final Duration maxRetryWait;
    private final String userAgent;
    private final SdkClock clock;
    private final HttpTransport transport;

    /** Holds checked values. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ClientConfig(
            Credentials credentials,
            String apiUrl,
            String ingestUrl,
            Duration timeout,
            Duration connectTimeout,
            int maxRetries,
            Duration maxRetryWait,
            String userAgent,
            SdkClock clock,
            HttpTransport transport) {
        this.credentials = credentials;
        this.apiUrl = apiUrl;
        this.ingestUrl = ingestUrl;
        this.timeout = timeout;
        this.connectTimeout = connectTimeout;
        this.maxRetries = maxRetries;
        this.maxRetryWait = maxRetryWait;
        this.userAgent = userAgent;
        this.clock = clock;
        this.transport = transport;
    }

    /** The credentials. */
    public Credentials credentials() {
        return credentials;
    }

    /** The REST API's base URL, without a trailing slash. */
    public String apiUrl() {
        return apiUrl;
    }

    /** The ingest API's base URL, without a trailing slash. */
    public String ingestUrl() {
        return ingestUrl;
    }

    /** The timeout of a whole call. */
    public Duration timeout() {
        return timeout;
    }

    /** The connect timeout. */
    public Duration connectTimeout() {
        return connectTimeout;
    }

    /** The retries of a call. */
    public int maxRetries() {
        return maxRetries;
    }

    /** The longest the SDK waits on a <code>Retry-After</code>. */
    public Duration maxRetryWait() {
        return maxRetryWait;
    }

    /** The <code>User-Agent</code>. */
    public String userAgent() {
        return userAgent;
    }

    /** The clock. */
    public SdkClock clock() {
        return clock;
    }

    /** The transport; the client never closes it. */
    public HttpTransport transport() {
        return transport;
    }

    @Override
    public String toString() {
        return "ClientConfig{apiUrl="
                + apiUrl
                + ", ingestUrl="
                + ingestUrl
                + ", timeout="
                + timeout
                + ", connectTimeout="
                + connectTimeout
                + ", maxRetries="
                + maxRetries
                + ", credentials="
                + credentials
                + "}";
    }
}
