package com.watchtower15.internal;

import com.watchtower15.RawResponse;
import com.watchtower15.SdkClock;
import com.watchtower15.api.models.ScansView;
import com.watchtower15.api.services.ScansService;
import com.watchtower15.api.services.ScansServiceAsync;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.WaiterTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Polls a scan until it has finished: through the client's clock, so a test never waits. */
public final class ScanWaiter {
    private final SdkClock clock;

    /** A waiter over a client's clock. */
    public ScanWaiter(SdkClock clock) {
        this.clock = clock;
    }

    private static void check(Duration timeout, Duration poll) {
        if (timeout.isNegative()) {
            throw new ConfigurationException(
                    "the timeout of waitUntilFinished must not be negative");
        }
        if (poll.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new ConfigurationException(
                    "the poll of waitUntilFinished must be at least 1 second");
        }
    }

    private static boolean finished(ScansView scan) {
        String status = scan.status();
        return !status.equals("queued") && !status.equals("running");
    }

    private static WaiterTimeoutException timeout(
            String uuid, Duration timeout, RawResponse<ScansView> last) {
        ScansView scan = last.parse();
        return new WaiterTimeoutException(
                "scan "
                        + uuid
                        + " had not finished after "
                        + timeout.toSeconds()
                        + " seconds (status "
                        + scan.status()
                        + ")",
                scan,
                last.info());
    }

    /** Polls on the calling thread. */
    public ScansView awaitFinished(
            ScansService scans, String scanUuid, Duration timeout, Duration poll) {
        check(timeout, poll);
        long start = clock.nanoTime();
        while (true) {
            RawResponse<ScansView> raw = scans.withRawResponse().view(scanUuid);
            ScansView scan = raw.parse();
            if (finished(scan)) {
                return scan;
            }
            long remaining = timeout.toNanos() - (clock.nanoTime() - start);
            if (remaining <= 0) {
                throw timeout(scanUuid, timeout, raw);
            }
            try {
                clock.sleep(poll.toNanos() < remaining ? poll : Duration.ofNanos(remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new WaiterTimeoutException(
                        "the wait for scan " + scanUuid + " was interrupted", scan, raw.info());
            }
        }
    }

    /** Polls without holding a thread. */
    public CompletableFuture<ScansView> awaitFinishedAsync(
            ScansServiceAsync scans, String scanUuid, Duration timeout, Duration poll) {
        try {
            check(timeout, poll);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        CompletableFuture<ScansView> result = new CompletableFuture<>();
        pollAgain(scans, scanUuid, timeout, poll, clock.nanoTime(), result);
        return result;
    }

    @SuppressWarnings("FutureReturnValueIgnored") // every outcome is routed into `result`
    private void pollAgain(
            ScansServiceAsync scans,
            String uuid,
            Duration timeout,
            Duration poll,
            long start,
            CompletableFuture<ScansView> result) {
        CompletableFuture<RawResponse<ScansView>> view;
        try {
            view = scans.withRawResponse().view(uuid);
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
            return;
        }
        view.whenComplete((raw, error) -> {
            if (error != null) {
                result.completeExceptionally(error);
                return;
            }
            ScansView scan = raw.parse();
            if (finished(scan)) {
                result.complete(scan);
                return;
            }
            long remaining = timeout.toNanos() - (clock.nanoTime() - start);
            if (remaining <= 0) {
                result.completeExceptionally(timeout(uuid, timeout, raw));
                return;
            }
            clock.delay(poll.toNanos() < remaining ? poll : Duration.ofNanos(remaining))
                    .whenComplete((v, e) -> {
                        if (e != null) {
                            result.completeExceptionally(e);
                        } else {
                            pollAgain(scans, uuid, timeout, poll, start, result);
                        }
                    });
        });
    }
}
