package com.watchtower15.internal;

import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import java.util.concurrent.CompletableFuture;

/**
 * A transport that is told which operation a request belongs to: the fakes answer by operation id.
 */
public interface OperationTransport extends HttpTransport {
    /** As execute, naming the operation. */
    TransportResponse execute(String operation, TransportRequest request, TransportOptions options);

    /** As executeAsync, naming the operation. */
    CompletableFuture<TransportResponse> executeAsync(
            String operation, TransportRequest request, TransportOptions options);
}
