package com.watchtower15.http;

import com.watchtower15.errors.ApiConnectionException;
import java.util.concurrent.CompletableFuture;

/**
 * What a client sends through: every status is an answer, and only an ApiConnectionException is
 * thrown.
 */
public interface HttpTransport {
    /** Sends a request and waits for the whole answer. */
    TransportResponse execute(TransportRequest request, TransportOptions options)
            throws ApiConnectionException;

    /** Sends a request; the future fails with an ApiConnectionException. */
    CompletableFuture<TransportResponse> executeAsync(
            TransportRequest request, TransportOptions options);
}
