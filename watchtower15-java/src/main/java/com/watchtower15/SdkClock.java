package com.watchtower15;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

/** The clock every wait and every timestamp of the SDK goes through. */
public interface SdkClock {
    /** The current instant. */
    Instant now();

    /** A monotonic reading, in nanoseconds. */
    long nanoTime();

    /** Waits on the calling thread. */
    void sleep(Duration duration) throws InterruptedException;

    /** A future that completes after the duration, without holding a thread. */
    CompletableFuture<Void> delay(Duration duration);
}
