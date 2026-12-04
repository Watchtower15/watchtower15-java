package com.watchtower15.internal.metrics;

import com.watchtower15.RequestOptions;
import com.watchtower15.SdkClock;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.AuthenticationException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.PermissionException;
import com.watchtower15.ingest.IngestResult;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.ingest.MetricsPublisher;
import com.watchtower15.internal.Sender;
import com.watchtower15.internal.ShutdownHooks;
import com.watchtower15.internal.generated.House;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.metrics.FlushReport;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The aggregator: minute buckets in memory, frozen into chunks with fixed keys, sent oldest first.
 */
public final class DefaultAggregator implements Aggregator {
    private static final System.Logger LOG = System.getLogger("com.watchtower15.metrics");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final int MAX_KEY_LENGTH = 100;
    private static final int MAX_KEYS = 10_000;
    private static final int CHUNK = 1_000;
    private static final long LATE_GRACE_S = 5;
    private static final long CLOSED_AFTER_S = 65;
    private static final long TICK_SECOND = 6;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WatchTower15Client client;
    private final @Nullable Map<String, MetricType> allowList;
    private final @Nullable String heartbeat;
    private final boolean enabled;
    private final int maxBuckets;
    private final int maxRequests;
    private final Duration timeout;
    private final Duration connectTimeout;
    private final boolean hook;
    private final Duration shutdownTimeout;
    private final boolean manual;
    private final List<String> configProblems = new ArrayList<>();

    private final ConcurrentHashMap<Long, Bucket> buckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LongAdder> errors = new ConcurrentHashMap<>();
    private final ReentrantLock runLock = new ReentrantLock();
    private final TreeMap<Long, List<Frozen>> pending = new TreeMap<>();
    private final Object startLock = new Object();
    private final AtomicBoolean started = new AtomicBoolean();
    private final Thread shutdownThread;
    private @Nullable ScheduledExecutorService flusher;
    private long lastHeartbeatMinute = Long.MIN_VALUE;
    private volatile boolean closed;
    private @Nullable FlushReport closeReport;

    /** Built by <code>Aggregator.builder(client).build()</code>. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public DefaultAggregator(
            WatchTower15Client client,
            @Nullable Map<String, MetricType> allowList,
            @Nullable String heartbeat,
            boolean enabled,
            int maxBuckets,
            int maxRequests,
            Duration timeout,
            Duration connectTimeout,
            boolean shutdownHook,
            Duration shutdownTimeout,
            boolean manualFlush) {
        this.client = client;
        this.enabled = enabled;
        this.manual = manualFlush;
        this.hook = shutdownHook && !manualFlush;
        this.shutdownTimeout = shutdownTimeout;
        this.maxBuckets = clamp(maxBuckets, House.AGGREGATOR_MAX_BUCKETS_CLAMP, "maxBuckets");
        this.maxRequests = clamp(maxRequests, House.AGGREGATOR_MAX_REQUESTS_CLAMP, "maxRequests");
        this.timeout = clampDuration(timeout, 500, 10_000, "timeout");
        this.connectTimeout =
                clampDuration(connectTimeout, 100, this.timeout.toMillis(), "connectTimeout");
        Map<String, MetricType> allowed = null;
        if (allowList != null) {
            allowed = new LinkedHashMap<>();
            for (Map.Entry<String, MetricType> e : allowList.entrySet()) {
                if (!validKey(e.getKey())) {
                    configProblems.add(
                            "allowList: the key '" + e.getKey() + "' is not a valid metric key");
                } else {
                    allowed.put(e.getKey(), e.getValue());
                }
            }
        }
        this.allowList = allowed;
        if (heartbeat != null && !validKey(heartbeat)) {
            configProblems.add("heartbeat: the key '" + heartbeat + "' is not a valid metric key");
            this.heartbeat = null;
        } else {
            this.heartbeat = heartbeat;
        }
        this.shutdownThread = new Thread(this::shutdown, "watchtower15-metrics-shutdown");
    }

    private int clamp(int value, List<Double> bounds, String name) {
        int low = bounds.get(0).intValue();
        int high = bounds.get(1).intValue();
        if (value < low || value > high) {
            configProblems.add(
                    name
                            + ": "
                            + value
                            + " is outside "
                            + low
                            + " to "
                            + high
                            + " and was clamped");
            return Math.max(low, Math.min(high, value));
        }
        return value;
    }

    private Duration clampDuration(Duration value, long lowMs, long highMs, String name) {
        long ms = value.toMillis();
        if (ms < lowMs || ms > highMs) {
            configProblems.add(
                    name
                            + ": "
                            + ms
                            + " ms is outside "
                            + lowMs
                            + " to "
                            + highMs
                            + " ms and was clamped");
            return Duration.ofMillis(Math.max(lowMs, Math.min(highMs, ms)));
        }
        return value;
    }

    private static boolean validKey(String key) {
        return key.length() <= MAX_KEY_LENGTH && KEY.matcher(key).matches();
    }

    // ---------------------------------------------------------------- writes

    @Override
    public void increment(String key) {
        increment(key, 1);
    }

    @Override
    public void increment(String key, long by) {
        if (!enabled || closed) {
            return;
        }
        try {
            if (by < 0) {
                count("negative_count");
                return;
            }
            write(key, MetricType.COUNT, by, 0, true);
        } catch (RuntimeException e) {
            count("internal");
        }
    }

    @Override
    public void gauge(String key, double value) {
        if (!enabled || closed) {
            return;
        }
        try {
            if (!Double.isFinite(value)) {
                count("invalid_value");
                return;
            }
            write(key, MetricType.LEVEL, 0, value, true);
        } catch (RuntimeException e) {
            count("internal");
        }
    }

    private void write(String key, MetricType type, long by, double level, boolean checkAllow) {
        if (!validKey(key)) {
            count("invalid_key");
            return;
        }
        if (checkAllow && allowList != null) {
            MetricType allowed = allowList.get(key);
            if (allowed == null) {
                count("not_allowed");
                return;
            }
            if (!allowed.equals(type)) {
                count("type_conflict");
                return;
            }
        }
        long minute = Math.floorDiv(clock().now().getEpochSecond(), 60);
        ensureStarted();
        for (int attempt = 0; attempt < 3; attempt++) {
            Bucket bucket = buckets.computeIfAbsent(minute, m -> new Bucket());
            bucket.lock.readLock().lock();
            try {
                if (bucket.sealed) {
                    continue;
                }
                if (clock().now().getEpochSecond() >= (minute + 1) * 60 + LATE_GRACE_S) {
                    count("late_write");
                    return;
                }
                bucket.put(this, key, type, by, level);
                return;
            } finally {
                bucket.lock.readLock().unlock();
            }
        }
        count("late_write");
    }

    private SdkClock clock() {
        return client.ingest().metrics().clock();
    }

    private void count(String name) {
        errors.computeIfAbsent(name, n -> new LongAdder()).increment();
    }

    private void ensureStarted() {
        if (started.get()) {
            return;
        }
        synchronized (startLock) {
            if (started.get() || closed) {
                return;
            }
            started.set(true);
            if (manual) {
                return;
            }
            ScheduledExecutorService service =
                    Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread t = new Thread(r, "watchtower15-metrics-flusher");
                        t.setDaemon(true);
                        return t;
                    });
            flusher = service;
            scheduleNext(service);
            if (hook) {
                ShutdownHooks.add(shutdownThread);
            }
        }
    }

    @SuppressWarnings("FutureReturnValueIgnored")
    private void scheduleNext(ScheduledExecutorService service) {
        long nowMs = clock().now().toEpochMilli();
        long minuteStart = Math.floorDiv(nowMs, 60_000L) * 60_000L;
        long next = minuteStart + TICK_SECOND * 1000;
        if (next <= nowMs) {
            next += 60_000L;
        }
        try {
            service.schedule(
                    () -> {
                        try {
                            tick();
                        } catch (RuntimeException e) {
                            count("internal");
                        } finally {
                            if (!closed) {
                                scheduleNext(service);
                            }
                        }
                    },
                    next - nowMs,
                    TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // Closed while scheduling.
        }
    }

    private void tick() {
        if (!closed) {
            run(false, Duration.ofSeconds(House.AGGREGATOR_DEADLINE_S), false);
        }
    }

    // ---------------------------------------------------------------- flushes

    @Override
    public FlushReport flushClosed() {
        if (!enabled) {
            return disabled();
        }
        return run(false, Duration.ofSeconds(House.AGGREGATOR_DEADLINE_S), false);
    }

    @Override
    public FlushReport flush(Duration timeout) {
        if (!enabled) {
            return disabled();
        }
        return run(true, timeout, true);
    }

    @Override
    public FlushReport close(Duration timeout) {
        synchronized (this) {
            if (closeReport != null) {
                return closeReport;
            }
            FlushReport report = enabled ? run(true, timeout, true) : disabled();
            closed = true;
            ScheduledExecutorService service = flusher;
            if (service != null) {
                service.shutdownNow();
            }
            if (started.get() && hook) {
                ShutdownHooks.remove(shutdownThread);
            }
            closeReport = report;
            return report;
        }
    }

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

    @Override
    public List<String> configProblems() {
        return List.copyOf(configProblems);
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    private FlushReport disabled() {
        return FlushReport.of("disabled", null, Map.of(), configProblems());
    }

    private FlushReport run(boolean finalFlush, Duration limit, boolean wait) {
        boolean locked;
        try {
            locked =
                    wait
                            ? runLock.tryLock(limit.toMillis(), TimeUnit.MILLISECONDS)
                            : runLock.tryLock();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return FlushReport.of("locked", "interrupted", drainErrors(), configProblems());
        }
        if (!locked) {
            return FlushReport.of("locked", null, Map.of(), configProblems());
        }
        try {
            return runLocked(finalFlush, limit);
        } finally {
            runLock.unlock();
        }
    }

    private FlushReport runLocked(boolean finalFlush, Duration limit) {
        SdkClock clock = clock();
        long startNs = clock.nanoTime();
        Duration deadline = limit;
        Run run = new Run();
        long nowSec = clock.now().getEpochSecond();
        long currentMinute = Math.floorDiv(nowSec, 60);
        if (heartbeat != null && lastHeartbeatMinute != currentMinute) {
            lastHeartbeatMinute = currentMinute;
            write(heartbeat, MetricType.COUNT, 1, 0, false);
            run.heartbeat = true;
        }
        long closedUpTo = Math.floorDiv(nowSec - CLOSED_AFTER_S, 60);
        String tokenHash = null;
        try {
            tokenHash = client.ingest().metrics().tokenHash();
        } catch (ConfigurationException e) {
            count("config");
            run.stop = "config";
        }
        // Drop what is too old, frozen or not.
        long oldest = currentMinute - maxBuckets;
        for (Long minute : new ArrayList<>(buckets.keySet())) {
            if (minute < oldest) {
                Bucket b = buckets.remove(minute);
                if (b != null) {
                    run.bucketsDropped++;
                    count("dropped_age");
                }
            }
        }
        for (Long minute : new ArrayList<>(pending.keySet())) {
            if (minute < oldest) {
                pending.remove(minute);
                run.bucketsDropped++;
                count("dropped_age");
            }
        }
        if (tokenHash != null) {
            List<Long> due = new ArrayList<>();
            for (Long minute : buckets.keySet()) {
                if (finalFlush || minute <= closedUpTo) {
                    due.add(minute);
                }
            }
            due.sort(Comparator.naturalOrder());
            for (Long minute : due) {
                Bucket b = buckets.remove(minute);
                if (b == null) {
                    continue;
                }
                List<Frozen> frozen = b.freeze(minute, tokenHash);
                if (frozen.isEmpty()) {
                    run.bucketsEmpty++;
                } else {
                    pending.computeIfAbsent(minute, m -> new ArrayList<>()).addAll(frozen);
                }
            }
            send(run, clock, startNs, deadline);
        }
        return run.report(this);
    }

    private void send(Run run, SdkClock clock, long startNs, Duration limit) {
        MetricsPublisher publisher = client.ingest().metrics();
        for (Long minute : new ArrayList<>(pending.keySet())) {
            List<Frozen> chunks = pending.get(minute);
            if (chunks == null) {
                continue;
            }
            for (Frozen chunk : chunks) {
                if (chunk.done) {
                    continue;
                }
                if (run.stop != null) {
                    return;
                }
                if (run.requests >= maxRequests) {
                    run.stop = "max_requests";
                    return;
                }
                Duration remaining = limit.minus(Duration.ofNanos(clock.nanoTime() - startNs));
                if (remaining.isZero() || remaining.isNegative()) {
                    run.stop = "timeout";
                    return;
                }
                Duration t = remaining.compareTo(timeout) < 0 ? remaining : timeout;
                RequestOptions options =
                        RequestOptions.builder()
                                .timeout(t)
                                .connectTimeout(
                                        connectTimeout.compareTo(t) < 0 ? connectTimeout : t)
                                .maxRetries(0)
                                .build();
                run.requests++;
                try {
                    IngestResult result = publisher.push(chunk.points, chunk.key, options);
                    chunk.done = true;
                    run.points += result.count();
                    result.rejected().forEach((k, v) -> run.rejected.merge(k, v, Long::sum));
                } catch (RuntimeException e) {
                    if (!handleFailure(run, chunk, e)) {
                        return;
                    }
                }
            }
            if (chunks.stream().allMatch(c -> c.done)) {
                pending.remove(minute);
                run.bucketsSent++;
            }
        }
    }

    /** Applies the status table; true when the run goes on to the next chunk. */
    private boolean handleFailure(Run run, Frozen chunk, RuntimeException e) {
        if (e instanceof AuthenticationException || e instanceof PermissionException) {
            count("auth");
            run.stop = "auth";
            return false;
        }
        if (e instanceof ConfigurationException) {
            count("config");
            run.stop = "config";
            return false;
        }
        if (e instanceof ApiConnectionException) {
            count("transport");
            run.stop = "transport";
            return false;
        }
        if (e instanceof ApiException api) {
            int status = api.statusCode().orElse(-1);
            if (status >= 300 && status < 400) {
                count("redirect");
                run.stop = "redirect";
                return false;
            }
            if (status >= 400 && status < 500 && status != 408 && status != 429) {
                chunk.done = true;
                run.chunksDropped++;
                count("dropped_rejected");
                return true;
            }
        }
        count("internal");
        run.stop = "internal";
        return false;
    }

    private Map<String, Long> drainErrors() {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, LongAdder> e : errors.entrySet()) {
            long n = e.getValue().sumThenReset();
            if (n != 0) {
                out.put(e.getKey(), n);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- state

    private static final class Run {
        int bucketsSent;
        int bucketsEmpty;
        int bucketsDropped;
        int chunksDropped;
        int requests;
        long points;
        final Map<String, Long> rejected = new LinkedHashMap<>();
        @Nullable String stop;
        boolean heartbeat;

        FlushReport report(DefaultAggregator owner) {
            Map<String, Long> errs = owner.drainErrors();
            if (!errs.isEmpty()) {
                LOG.log(System.Logger.Level.WARNING, "WatchTower15 metrics aggregator: " + errs);
            }
            return new FlushReport(
                    "flushed",
                    bucketsSent,
                    bucketsEmpty,
                    bucketsDropped,
                    chunksDropped,
                    requests,
                    points,
                    rejected,
                    stop,
                    errs,
                    owner.configProblems(),
                    heartbeat);
        }
    }

    private static final class Frozen {
        final List<MetricPoint> points;
        final String key;
        boolean done;

        Frozen(List<MetricPoint> points, String key) {
            this.points = points;
            this.key = key;
        }
    }

    private static final class Cell {
        final boolean count;
        final LongAdder adder = new LongAdder();
        volatile double level;

        Cell(boolean count) {
            this.count = count;
        }
    }

    private static final class Bucket {
        final ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
        final AtomicInteger keys = new AtomicInteger();
        final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        volatile boolean sealed;

        void put(DefaultAggregator owner, String key, MetricType type, long by, double level) {
            Cell cell = cells.get(key);
            if (cell == null) {
                if (keys.incrementAndGet() > MAX_KEYS) {
                    keys.decrementAndGet();
                    owner.count("too_many_keys");
                    return;
                }
                Cell fresh = new Cell(MetricType.COUNT.equals(type));
                Cell existing = cells.putIfAbsent(key, fresh);
                if (existing != null) {
                    keys.decrementAndGet();
                    cell = existing;
                } else {
                    cell = fresh;
                }
            }
            if (cell.count != MetricType.COUNT.equals(type)) {
                owner.count("type_conflict");
                return;
            }
            if (cell.count) {
                cell.adder.add(by);
            } else {
                cell.level = level;
            }
        }

        List<Frozen> freeze(long minute, String tokenHash) {
            lock.writeLock().lock();
            try {
                sealed = true;
            } finally {
                lock.writeLock().unlock();
            }
            List<String> names = new ArrayList<>(cells.keySet());
            names.sort(Comparator.naturalOrder());
            if (names.isEmpty()) {
                return List.of();
            }
            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            String nonceHash = Sender.sha256(nonce);
            Instant at = Instant.ofEpochSecond(minute * 60);
            List<Frozen> out = new ArrayList<>();
            for (int from = 0, index = 0; from < names.size(); from += CHUNK, index++) {
                List<MetricPoint> points = new ArrayList<>();
                StringBuilder canonical = new StringBuilder();
                for (String name : names.subList(from, Math.min(names.size(), from + CHUNK))) {
                    Cell cell = cells.get(name);
                    if (cell == null) {
                        continue;
                    }
                    MetricPoint point =
                            cell.count
                                    ? MetricPoint.builder()
                                            .metric(name)
                                            .metricType(MetricType.COUNT)
                                            .value(cell.adder.sum())
                                            .recordedAt(at)
                                            .build()
                                    : MetricPoint.builder()
                                            .metric(name)
                                            .metricType(MetricType.LEVEL)
                                            .value(cell.level)
                                            .recordedAt(at)
                                            .build();
                    points.add(point);
                    canonical
                            .append(name)
                            .append(':')
                            .append(
                                    cell.count
                                            ? "count:" + cell.adder.sum()
                                            : "level:" + cell.level)
                            .append('\n');
                }
                String chunkHash =
                        Sender.sha256(canonical.toString().getBytes(StandardCharsets.UTF_8));
                String material =
                        tokenHash + "|" + nonceHash + "|60|" + minute + "|" + index + "|"
                                + chunkHash;
                String key = "wt15agg-" + Sender.sha256(material.getBytes(StandardCharsets.UTF_8));
                out.add(new Frozen(points, key));
            }
            return out;
        }
    }
}
