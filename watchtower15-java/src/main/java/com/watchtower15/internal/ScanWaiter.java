package com.watchtower15.internal;

import com.watchtower15.api.models.ScansView;
import com.watchtower15.api.services.ScansService;
import com.watchtower15.api.services.ScansServiceAsync;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Polls a scan until it has finished. */
public final class ScanWaiter {
    private ScanWaiter() {}

    /** Polls on the calling thread. */
    public ScansView awaitFinished(
            ScansService scans, String scanUuid, Duration timeout, Duration poll) {
        throw new UnsupportedOperationException();
    }

    /** Polls without holding a thread. */
    public CompletableFuture<ScansView> awaitFinishedAsync(
            ScansServiceAsync scans, String scanUuid, Duration timeout, Duration poll) {
        throw new UnsupportedOperationException();
    }
}
