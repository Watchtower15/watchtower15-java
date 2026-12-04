package com.watchtower15.logs;

import com.watchtower15.RequestOptions;
import com.watchtower15.SdkClock;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.InvalidPayloadException;
import com.watchtower15.errors.LogVolumeLimitException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.ingest.IngestResult;
import com.watchtower15.ingest.LogLine;
import com.watchtower15.ingest.LogsPublisher;
import com.watchtower15.internal.ShutdownHooks;
import com.watchtower15.internal.generated.House;
import com.watchtower15.internal.logs.LogReports;
import com.watchtower15.internal.logs.LogState;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * A bounded queue of log lines and a thread that ships them: {@link #offer} never blocks and never
 * throws. The appenders, the conformance runner and a caller's own logging sit on it.
 */
public final class LogShipper implements AutoCloseable {
    private static final Pattern STREAM = Pattern.compile("[A-Za-z0-9._/@:+-]{1,255}");
    private static final int BATCH = (int) House.CAPS_LOGS_MAX_ITEMS;
    private static final Duration HOLD = Duration.ofSeconds(60);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration FAILURE_REPORT = Duration.ofMinutes(1);

    private final WatchTower15Client client;
    private final @Nullable String stream;
    private final Duration flushInterval;
    private final Duration shutdownTimeout;
    private final boolean manual;
    private final boolean hook;
    private final ArrayBlockingQueue<LogLine> queue;
    private final ConcurrentHashMap<String, LongAdder> notSent = new ConcurrentHashMap<>();
    private final ReentrantLock sendLock = new ReentrantLock();
    private final Object startLock = new Object();
    private final Object wake = new Object();
    private final Thread shutdownThread = new Thread(this::shutdown, "watchtower15-logs-shutdown");
    private boolean started;
    private boolean woken;
    private @Nullable Thread shipper;
    private volatile boolean closing;
    private volatile boolean closed;
    private volatile @Nullable String hash;
    private volatile @Nullable LogFlushReport last;
    private @Nullable LogFlushReport closeReport;

    private LogShipper(Builder b) {
        this.client = b.client;
        this.stream = b.stream != null && STREAM.matcher(b.stream).matches() ? b.stream : null;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, b.queueCapacity));
        long seconds = Math.max(1, Math.min(60, b.flushInterval.toSeconds()));
        this.flushInterval = Duration.ofSeconds(seconds);
        this.shutdownTimeout = b.shutdownTimeout;
        this.manual = b.manualFlush;
        this.hook = b.shutdownHook && !b.manualFlush;
    }

    /** A builder over the client whose logs token, URL and transport the pipe sends with. */
    public static Builder builder(WatchTower15Client client) {
        return new Builder(client);
    }

    /** Queues a line; false when it was dropped. Never blocks and never throws. */
    public boolean offer(LogLine line) {
        try {
            if (closing) {
                count("closed", 1);
                return false;
            }
            String block = state().blocked(clock().now());
            if (block != null) {
                count(block, 1);
                return false;
            }
            if (!queue.offer(prepare(line))) {
                count("overflow", 1);
                return false;
            }
            ensureStarted();
            if (queue.size() >= BATCH) {
                wakeUp();
            }
            return true;
        } catch (RuntimeException e) {
            try {
                count("internal", 1);
            } catch (RuntimeException ignored) {
                // Nothing may escape.
            }
            return false;
        }
    }

    /** Sends what is queued and returns what happened. */
    public LogFlushReport flush() {
        sendLock.lock();
        try {
            return send(null);
        } finally {
            sendLock.unlock();
        }
    }

    /** The report of the latest send, the thread's included; null before any. */
    public @Nullable LogFlushReport lastFlushReport() {
        return last;
    }

    /**
     * Sends what is queued within the timeout, then stops; a second call returns the first's
     * report.
     */
    public LogFlushReport close(Duration timeout) {
        synchronized (this) {
            if (closeReport != null) {
                return closeReport;
            }
            closing = true;
            LogFlushReport report;
            boolean locked = false;
            try {
                locked = sendLock.tryLock(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (locked) {
                try {
                    report = send(timeout);
                } finally {
                    sendLock.unlock();
                }
            } else {
                report = new LogFlushReport(0, drainCounts(), 0, "timeout");
            }
            closed = true;
            Thread t = shipper;
            if (t != null) {
                synchronized (wake) {
                    woken = true;
                    wake.notifyAll();
                }
            }
            synchronized (startLock) {
                if (started && hook) {
                    ShutdownHooks.remove(shutdownThread);
                }
            }
            closeReport = report;
            return report;
        }
    }

    /** Closes with the builder's <code>shutdownTimeout</code>. */
    @Override
    public void close() {
        close(shutdownTimeout);
    }

    private void shutdown() {
        try {
            close(shutdownTimeout);
        } catch (RuntimeException e) {
            // A hook never throws.
        }
    }

    // ------------------------------------------------------------------ internals

    private SdkClock clock() {
        return client.ingest().logs().clock();
    }

    private LogState state() {
        String h = hash;
        if (h == null) {
            try {
                h = client.ingest().logs().tokenHash();
                hash = h;
            } catch (ConfigurationException e) {
                h = "no-token";
            }
        }
        return LogState.of(h);
    }

    private void count(String reason, long n) {
        notSent.computeIfAbsent(reason, r -> new LongAdder()).add(n);
    }

    private Map<String, Long> drainCounts() {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, LongAdder> e : notSent.entrySet()) {
            long n = e.getValue().sumThenReset();
            if (n != 0) {
                out.put(e.getKey(), n);
            }
        }
        return out;
    }

    private LogLine prepare(LogLine line) {
        String own = line.streamName();
        String chosen = own != null && STREAM.matcher(own).matches() ? own : stream;
        if (java.util.Objects.equals(chosen, own)) {
            return line;
        }
        return LogLine.builder()
                .message(line.message())
                .loggedAt(line.loggedAt())
                .logLevel(line.logLevel())
                .streamName(chosen)
                .rawLine(line.rawLine())
                .build();
    }

    private void ensureStarted() {
        if (started) {
            return;
        }
        synchronized (startLock) {
            if (started || closing) {
                return;
            }
            started = true;
            if (manual) {
                return;
            }
            Thread t = new Thread(this::loop, "watchtower15-logs-shipper");
            t.setDaemon(true);
            shipper = t;
            t.start();
            if (hook) {
                ShutdownHooks.add(shutdownThread);
            }
        }
    }

    private void wakeUp() {
        synchronized (wake) {
            woken = true;
            wake.notifyAll();
        }
    }

    private void loop() {
        while (!closed) {
            synchronized (wake) {
                if (!woken) {
                    try {
                        wake.wait(flushInterval.toMillis());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                woken = false;
            }
            if (closed) {
                return;
            }
            if (sendLock.tryLock()) {
                try {
                    send(null);
                } catch (RuntimeException e) {
                    count("internal", 1);
                } finally {
                    sendLock.unlock();
                }
            }
        }
    }

    private LogFlushReport send(@Nullable Duration limit) {
        List<LogLine> drained = new ArrayList<>();
        queue.drainTo(drained);
        long sent = 0;
        int requests = 0;
        String failure = null;
        if (!drained.isEmpty()) {
            LogsPublisher logs = client.ingest().logs();
            String digest = null;
            try {
                digest = logs.tokenHash();
            } catch (ConfigurationException e) {
                count("missing_token", drained.size());
                failure = "missing_token";
                if (LogState.of("no-token").reportDue("missing_token", clock().now(), HOUR)) {
                    LogReports.warn(
                            "WatchTower15 log shipping: missing_token; lines are dropped until a"
                                    + " logs token is set");
                }
            }
            if (digest != null) {
                LogState state = state();
                Instant now = clock().now();
                String block = state.blocked(now);
                if (block != null) {
                    count(block, drained.size());
                } else {
                    List<LogLine> batch = new ArrayList<>();
                    for (LogLine line : drained) {
                        if (line.message().isBlank()) {
                            count("invalid_payload", 1);
                        } else {
                            batch.add(line);
                        }
                    }
                    if (!batch.isEmpty()) {
                        Duration timeout = Duration.ofSeconds(House.LOGS_TIMEOUT_S);
                        if (limit != null && limit.compareTo(timeout) < 0) {
                            timeout = limit;
                        }
                        Duration connect = Duration.ofSeconds(House.LOGS_CONNECT_TIMEOUT_S);
                        if (connect.compareTo(timeout) > 0) {
                            connect = timeout;
                        }
                        RequestOptions options =
                                RequestOptions.builder()
                                        .timeout(timeout)
                                        .connectTimeout(connect)
                                        .maxRetries((int) House.LOGS_MAX_RETRIES)
                                        .maxRetryWait(
                                                Duration.ofSeconds(House.LOGS_MAX_RETRY_WAIT_S))
                                        .build();
                        try {
                            IngestResult result = logs.push(batch, options);
                            sent = result.sent();
                            requests = result.chunks();
                        } catch (RuntimeException e) {
                            long done = 0;
                            if (e instanceof ApiException api
                                    && api.partialResult().orElse(null)
                                            instanceof IngestResult partial) {
                                done = partial.sent();
                                requests = partial.chunks();
                            }
                            sent = done;
                            requests++;
                            failure = failed(e, state, now, batch.size() - done);
                        }
                    }
                }
            }
        }
        LogFlushReport report = new LogFlushReport(sent, drainCounts(), requests, failure);
        last = report;
        return report;
    }

    /**
     * Counts the lines under the reason, applies the volume stop and the holds, and returns the
     * reason.
     */
    private String failed(RuntimeException e, LogState state, Instant now, long unsent) {
        String reason;
        Duration interval = FAILURE_REPORT;
        if (e instanceof InvalidPayloadException) {
            reason = "invalid_payload";
        } else if (e instanceof ConfigurationException) {
            reason = "config";
        } else if (e instanceof LogVolumeLimitException v) {
            reason = "volume_limit";
            Duration wait = HOUR;
            if (v.retryAfter().isPresent()) {
                wait = v.retryAfter().get();
            } else if (v.resumesAt().isPresent()) {
                wait = Duration.between(now, v.resumesAt().get());
            }
            if (wait.compareTo(HOUR) > 0 || wait.isNegative()) {
                wait = HOUR;
            }
            state.stopUntil(now.plus(wait));
            interval = HOUR;
        } else if (e instanceof RateLimitException r) {
            reason = "rate_limited";
            Duration wait = r.retryAfter().orElse(HOLD);
            state.hold(now, wait.compareTo(HOUR) > 0 ? HOUR : wait);
        } else if (e instanceof ApiConnectionException) {
            reason = "connection";
            state.hold(now, HOLD);
        } else if (e instanceof ApiException api) {
            int status = api.statusCode().orElse(0);
            reason = status == 0 ? "internal" : "rejected_" + status;
            if (status == 403 || status >= 500) {
                state.hold(now, HOLD);
            }
        } else {
            reason = "internal";
        }
        if (unsent > 0) {
            count(reason, unsent);
        }
        if (state.reportDue(reason, now, interval)) {
            long more = state.takeSuppressed(reason);
            LogReports.warn(
                    "WatchTower15 log shipping: "
                            + reason
                            + (more > 0 ? " (" + more + " more since the last report)" : "")
                            + "; lines are dropped while it lasts");
        }
        return reason;
    }

    /** Builds a shipper. */
    public static final class Builder {
        private final WatchTower15Client client;
        private @Nullable String stream;
        private int queueCapacity = 10_000;
        private Duration flushInterval = Duration.ofSeconds(5);
        private Duration shutdownTimeout = Duration.ofSeconds(3);
        private boolean manualFlush;
        private boolean shutdownHook = true;

        Builder(WatchTower15Client client) {
            this.client = client;
        }

        /** The stream name of lines that carry none: <code>[A-Za-z0-9._/@:+-]{1,255}</code>. */
        public Builder stream(@Nullable String stream) {
            this.stream = stream;
            return this;
        }

        /** How many lines wait; a full queue drops the new line. Default 10,000. */
        public Builder queueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
            return this;
        }

        /** How often the thread sends: 1 to 60 seconds, default 5. */
        public Builder flushInterval(Duration flushInterval) {
            this.flushInterval = flushInterval;
            return this;
        }

        /** How long <code>close()</code> and the shutdown hook wait: default 3 seconds. */
        public Builder shutdownTimeout(Duration shutdownTimeout) {
            this.shutdownTimeout = shutdownTimeout;
            return this;
        }

        /** No thread and no hook: the lines wait for <code>flush()</code> or <code>close</code>. */
        public Builder manualFlush(boolean manualFlush) {
            this.manualFlush = manualFlush;
            return this;
        }

        /** Whether a JVM shutdown hook closes the shipper (default true). */
        public Builder shutdownHook(boolean shutdownHook) {
            this.shutdownHook = shutdownHook;
            return this;
        }

        /** Builds the shipper; it starts no thread until the first line. */
        public LogShipper build() {
            return new LogShipper(this);
        }
    }
}
