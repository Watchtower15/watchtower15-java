package com.watchtower15.micrometer;

import com.watchtower15.RequestOptions;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.ingest.IngestResult;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.internal.generated.House;
import com.watchtower15.internal.pipe.Pipe;
import com.watchtower15.metrics.FlushReport;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.FunctionTimer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.step.StepMeterRegistry;
import io.micrometer.core.instrument.step.StepRegistryConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

/**
 * A Micrometer push registry over a fixed 60-second step that sends only the meters it is given:
 * every other meter is a no-op in this registry. Tags select series and are summed, never folded
 * into keys.
 */
public final class WatchTower15MeterRegistry extends StepMeterRegistry {
    private static final Duration STEP = Duration.ofSeconds(60);
    private static final int MAX_KEY = 100;

    private final WatchTower15Client client;
    private final List<MeterSelection> selections;
    private final List<String> problems;
    private final Map<String, Long> unsupported = new LinkedHashMap<>();
    private final TreeMap<Long, List<Pipe.Chunk>> pending = new TreeMap<>();
    private final Map<String, Long> errors = new LinkedHashMap<>();
    private long lastPublishedMinute = Long.MIN_VALUE;
    private boolean closing;
    private boolean partialSent;
    private @Nullable FlushReport lastReport;

    private WatchTower15MeterRegistry(
            WatchTower15Client client,
            Clock clock,
            List<MeterSelection> selections,
            List<String> problems) {
        super(stepConfig(), clock);
        this.client = client;
        this.selections = selections;
        this.problems = problems;
        Set<String> names = new HashSet<>();
        for (MeterSelection s : selections) {
            names.add(s.name());
        }
        config().meterFilter(MeterFilter.denyUnless(id -> names.contains(id.getName())));
    }

    private static StepRegistryConfig stepConfig() {
        return new StepRegistryConfig() {
            @Override
            public String prefix() {
                return "watchtower15";
            }

            @Override
            public @Nullable String get(String key) {
                return null;
            }

            @Override
            public Duration step() {
                return STEP;
            }
        };
    }

    /** A builder over the client whose metric token and URL the registry sends with. */
    public static Builder builder(WatchTower15Client client) {
        return new Builder(client);
    }

    /** The selections that were set aside, each named with its reason; the others work. */
    public List<String> configProblems() {
        return List.copyOf(problems);
    }

    @Override
    protected TimeUnit getBaseTimeUnit() {
        return TimeUnit.MILLISECONDS;
    }

    /** The report of the latest publish that sent or tried to send; empty before any. */
    public synchronized Optional<FlushReport> lastFlushReport() {
        return Optional.ofNullable(lastReport);
    }

    @Override
    public void close() {
        synchronized (this) {
            closing = true;
        }
        super.close();
    }

    @Override
    protected void publish() {
        synchronized (this) {
            try {
                publishStep();
            } catch (RuntimeException e) {
                // Micrometer's publishing thread must not see an exception.
                errors.merge("internal", 1L, Long::sum);
            }
        }
    }

    /** The §3.5 rules: which step is sent, and under which stamp. */
    private void publishStep() {
        long nowMinute = Math.floorDiv(clock.wallTime(), 60_000L);
        long completed = nowMinute - 1;
        long stampMinute;
        if (completed > lastPublishedMinute) {
            stampMinute = completed;
            lastPublishedMinute = completed;
        } else if (closing && !partialSent) {
            stampMinute = nowMinute;
            partialSent = true;
        } else {
            return;
        }
        List<MetricPoint> points = collect(Instant.ofEpochSecond(stampMinute * 60));
        FlushStats stats = new FlushStats();
        if (!points.isEmpty()) {
            try {
                String tokenHash = client.ingest().metrics().tokenHash();
                pending.computeIfAbsent(stampMinute, m -> new ArrayList<>())
                        .addAll(Pipe.freeze(stampMinute, tokenHash, points));
            } catch (ConfigurationException e) {
                errors.merge("config", 1L, Long::sum);
                stats.stop = "config";
            }
        }
        dropOld(nowMinute, stats);
        if (pending.isEmpty() && stats.stop == null && points.isEmpty()) {
            return;
        }
        if (stats.stop == null) {
            sendPending(stats);
        }
        Map<String, Long> drained = new LinkedHashMap<>(errors);
        errors.clear();
        lastReport =
                new FlushReport(
                        "flushed",
                        stats.stepsSent,
                        0,
                        stats.stepsDropped,
                        stats.chunksDropped,
                        stats.requests,
                        stats.points,
                        stats.rejected,
                        stats.stop,
                        drained,
                        configProblems(),
                        false);
    }

    private void dropOld(long nowMinute, FlushStats stats) {
        long oldest = nowMinute - House.AGGREGATOR_MAX_BUCKETS;
        for (Long minute : new ArrayList<>(pending.keySet())) {
            if (minute < oldest) {
                pending.remove(minute);
                stats.stepsDropped++;
                errors.merge("dropped_age", 1L, Long::sum);
            }
        }
    }

    private void sendPending(FlushStats stats) {
        com.watchtower15.ingest.MetricsPublisher publisher = client.ingest().metrics();
        com.watchtower15.SdkClock sdkClock = publisher.clock();
        long startNs = sdkClock.nanoTime();
        Duration limit = Duration.ofSeconds(House.AGGREGATOR_DEADLINE_S);
        for (Long minute : new ArrayList<>(pending.keySet())) {
            List<Pipe.Chunk> chunks = pending.get(minute);
            if (chunks == null) {
                continue;
            }
            for (Pipe.Chunk chunk : chunks) {
                if (chunk.isDone()) {
                    continue;
                }
                if (stats.requests >= House.AGGREGATOR_MAX_REQUESTS) {
                    stats.stop = "max_requests";
                    return;
                }
                Duration remaining = limit.minus(Duration.ofNanos(sdkClock.nanoTime() - startNs));
                if (remaining.isZero() || remaining.isNegative()) {
                    stats.stop = "timeout";
                    return;
                }
                Duration timeout = Duration.ofSeconds(House.AGGREGATOR_TIMEOUT_S);
                if (remaining.compareTo(timeout) < 0) {
                    timeout = remaining;
                }
                Duration connect = Duration.ofSeconds(House.AGGREGATOR_CONNECT_TIMEOUT_S);
                RequestOptions options =
                        RequestOptions.builder()
                                .timeout(timeout)
                                .connectTimeout(connect.compareTo(timeout) < 0 ? connect : timeout)
                                .maxRetries(0)
                                .build();
                stats.requests++;
                try {
                    IngestResult result = publisher.push(chunk.points(), chunk.key(), options);
                    chunk.markDone();
                    stats.points += result.count();
                    result.rejected().forEach((k, v) -> stats.rejected.merge(k, v, Long::sum));
                } catch (RuntimeException e) {
                    Pipe.Failure failure = Pipe.classify(e);
                    errors.merge(failure.counter(), 1L, Long::sum);
                    if (failure.drops()) {
                        chunk.markDone();
                        stats.chunksDropped++;
                    }
                    if (failure.stops()) {
                        stats.stop = failure.counter();
                        return;
                    }
                }
            }
            if (chunks.stream().allMatch(Pipe.Chunk::isDone)) {
                pending.remove(minute);
                stats.stepsSent++;
            }
        }
    }

    /** What one publish did, kept until its report is made. */
    private static final class FlushStats {
        int stepsSent;
        int stepsDropped;
        int chunksDropped;
        int requests;
        long points;
        final Map<String, Long> rejected = new LinkedHashMap<>();
        @Nullable String stop;
    }

    /** The client the registry sends with. */
    WatchTower15Client client() {
        return client;
    }

    /** How many series of a meter type nothing is sent for, by name of the type. */
    synchronized Map<String, Long> unsupported() {
        return new LinkedHashMap<>(unsupported);
    }

    // ------------------------------------------------------------------ the step's points

    /**
     * The step as points: every selected series summed into one point per statistic, each stamped
     * with the instant. A zero count, a step with no events and a NaN gauge give nothing.
     */
    synchronized List<MetricPoint> collect(Instant stamp) {
        List<MetricPoint> out = new ArrayList<>();
        for (MeterSelection selection : selections) {
            collectOne(selection, stamp, out);
        }
        return out;
    }

    private void collectOne(MeterSelection selection, Instant stamp, List<MetricPoint> out) {
        String key = selection.effectiveKey();
        List<MeterStatistic> wanted = selection.requestedStatistics();
        double count = 0;
        double total = 0;
        double max = Double.NEGATIVE_INFINITY;
        double active = 0;
        double duration = 0;
        boolean sawTimer = false;
        boolean sawFunctionTimer = false;
        boolean sawLongTask = false;
        boolean sawCounter = false;
        boolean sawGauge = false;
        double gauges = 0;
        double counters = 0;
        for (Meter meter : getMeters()) {
            if (!meter.getId().getName().equals(selection.name()) || !tagsMatch(meter, selection)) {
                continue;
            }
            if (meter instanceof TimeGauge timeGauge) {
                double v = timeGauge.value(TimeUnit.MILLISECONDS);
                if (!Double.isNaN(v)) {
                    sawGauge = true;
                    gauges += v;
                }
            } else if (meter instanceof Gauge gauge) {
                double v = gauge.value();
                if (!Double.isNaN(v)) {
                    sawGauge = true;
                    gauges += v;
                }
            } else if (meter instanceof Counter counter) {
                sawCounter = true;
                counters += counter.count();
            } else if (meter instanceof FunctionCounter counter) {
                sawCounter = true;
                counters += counter.count();
            } else if (meter instanceof Timer timer) {
                sawTimer = true;
                count += timer.count();
                total += timer.totalTime(TimeUnit.MILLISECONDS);
                max = Math.max(max, timer.max(TimeUnit.MILLISECONDS));
            } else if (meter instanceof FunctionTimer timer) {
                sawFunctionTimer = true;
                count += timer.count();
                total += timer.totalTime(TimeUnit.MILLISECONDS);
            } else if (meter instanceof DistributionSummary summary) {
                sawTimer = true;
                count += summary.count();
                total += summary.totalAmount();
                max = Math.max(max, summary.max());
            } else if (meter instanceof LongTaskTimer task) {
                sawLongTask = true;
                active += task.activeTasks();
                duration += task.duration(TimeUnit.MILLISECONDS);
            } else {
                unsupported.merge("unsupported_meter", 1L, Long::sum);
            }
        }
        if (sawGauge) {
            add(out, key, MetricType.LEVEL, gauges, stamp);
        }
        if (sawCounter && counters != 0) {
            add(out, key, MetricType.COUNT, counters, stamp);
        }
        if (sawTimer || sawFunctionTimer) {
            List<MeterStatistic> stats = wanted.isEmpty() ? List.of(MeterStatistic.COUNT) : wanted;
            for (MeterStatistic stat : stats) {
                if (stat == MeterStatistic.ACTIVE || stat == MeterStatistic.DURATION) {
                    lacks(selection, stat, "a timer or summary");
                    continue;
                }
                if (stat == MeterStatistic.MAX && !sawTimer) {
                    lacks(selection, stat, "a function timer");
                    continue;
                }
                if (count <= 0) {
                    continue;
                }
                switch (stat) {
                    case COUNT -> add(out, key + ".count", MetricType.COUNT, count, stamp);
                    case SUM -> add(out, key + ".sum", MetricType.COUNT, total, stamp);
                    case MEAN -> add(out, key + ".mean", MetricType.LEVEL, total / count, stamp);
                    case MAX -> add(out, key + ".max", MetricType.LEVEL, max, stamp);
                    default -> {
                        // ACTIVE and DURATION were refused above.
                    }
                }
            }
        }
        if (sawLongTask) {
            List<MeterStatistic> stats = wanted.isEmpty() ? List.of(MeterStatistic.ACTIVE) : wanted;
            for (MeterStatistic stat : stats) {
                if (stat == MeterStatistic.ACTIVE) {
                    add(out, key + ".active", MetricType.LEVEL, active, stamp);
                } else if (stat == MeterStatistic.DURATION) {
                    add(out, key + ".duration", MetricType.COUNT, duration, stamp);
                } else {
                    lacks(selection, stat, "a long task timer");
                }
            }
        }
        if (sawGauge && !wanted.isEmpty()) {
            for (MeterStatistic stat : wanted) {
                lacks(selection, stat, "a gauge");
            }
        }
        if (sawCounter && !wanted.isEmpty()) {
            for (MeterStatistic stat : wanted) {
                if (stat != MeterStatistic.COUNT) {
                    lacks(selection, stat, "a counter");
                }
            }
        }
    }

    private void lacks(MeterSelection selection, MeterStatistic stat, String type) {
        String message =
                "selection '"
                        + selection.effectiveKey()
                        + "': "
                        + stat.suffix()
                        + " is not a statistic of "
                        + type
                        + " and is not sent";
        if (!problems.contains(message)) {
            problems.add(message);
        }
    }

    private static boolean tagsMatch(Meter meter, MeterSelection selection) {
        for (Map.Entry<String, String> wanted : selection.tagFilter().entrySet()) {
            boolean found = false;
            for (Tag tag : meter.getId().getTagsAsIterable()) {
                if (tag.getKey().equals(wanted.getKey())
                        && tag.getValue().equals(wanted.getValue())) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static void add(
            List<MetricPoint> out, String key, MetricType type, double value, Instant stamp) {
        if (!Double.isFinite(value)) {
            return;
        }
        MetricPoint.Builder point =
                MetricPoint.builder().metric(key).metricType(type).recordedAt(stamp);
        if (value == Math.rint(value) && Math.abs(value) < 9.0e15) {
            point.value((long) value);
        } else {
            point.value(value);
        }
        out.add(point.build());
    }

    // ------------------------------------------------------------------ the builder

    /** Builds a registry. */
    public static final class Builder {
        private final WatchTower15Client client;
        private final List<MeterSelection> selections = new ArrayList<>();
        private final Set<String> reserved = new LinkedHashSet<>();
        private Clock clock = Clock.SYSTEM;
        private boolean start = true;

        Builder(WatchTower15Client client) {
            this.client = client;
        }

        /** Adds a selection: the registry sends no meter that is not named by one. */
        public Builder meter(MeterSelection selection) {
            selections.add(selection);
            return this;
        }

        /** Keys another pipe already sends: a selection on one is set aside and reported. */
        public Builder reservedKeys(Collection<String> keys) {
            reserved.addAll(keys);
            return this;
        }

        /** The clock the step is measured on; Micrometer's system clock by default. */
        public Builder clock(Clock clock) {
            this.clock = clock;
            return this;
        }

        /** Whether the build starts Micrometer's publishing thread (default true). */
        Builder start(boolean start) {
            this.start = start;
            return this;
        }

        /** Builds the registry; with no selection it sends nothing. */
        public WatchTower15MeterRegistry build() {
            List<String> problems = new ArrayList<>();
            List<MeterSelection> accepted = new ArrayList<>();
            Set<String> used = new HashSet<>(reserved);
            Set<String> wholeKeys = new HashSet<>(reserved);
            for (MeterSelection selection : selections) {
                String key = selection.effectiveKey();
                if (!validKey(key)) {
                    problems.add(
                            "selection '"
                                    + key
                                    + "' is not a valid metric key (at most 100 characters of"
                                    + " letters, digits, '.', '_' and '-', starting with a letter or digit)"
                                    + " and is set aside");
                    continue;
                }
                Set<String> emitted = new LinkedHashSet<>();
                emitted.add(key);
                for (MeterStatistic stat : selection.requestedStatistics()) {
                    emitted.add(key + "." + stat.suffix());
                }
                if (emitted.size() == 1) {
                    for (MeterStatistic stat : MeterStatistic.values()) {
                        emitted.add(key + "." + stat.suffix());
                    }
                }
                boolean clash = false;
                for (String candidate : emitted) {
                    if (used.contains(candidate) || candidate.length() > MAX_KEY) {
                        clash = true;
                    }
                }
                if (clash || wholeKeys.contains(key)) {
                    problems.add(
                            "selection '"
                                    + key
                                    + "' writes a key another selection or pipe already writes (or one over 100"
                                    + " characters) and is set aside");
                    continue;
                }
                used.addAll(emitted);
                wholeKeys.add(key);
                accepted.add(selection);
            }
            WatchTower15MeterRegistry registry =
                    new WatchTower15MeterRegistry(client, clock, accepted, problems);
            if (start && !accepted.isEmpty()) {
                registry.start(
                        new io.micrometer.core.instrument.util.NamedThreadFactory(
                                "watchtower15-micrometer"));
            }
            return registry;
        }

        private static boolean validKey(String key) {
            if (key.isEmpty() || key.length() > MAX_KEY) {
                return false;
            }
            char first = key.charAt(0);
            if (!Character.isLetterOrDigit(first) || first > 'z') {
                return false;
            }
            for (int i = 0; i < key.length(); i++) {
                char c = key.charAt(i);
                boolean ok =
                        (c >= 'a' && c <= 'z')
                                || (c >= 'A' && c <= 'Z')
                                || (c >= '0' && c <= '9')
                                || c == '.'
                                || c == '_'
                                || c == '-';
                if (!ok) {
                    return false;
                }
            }
            return true;
        }
    }
}
