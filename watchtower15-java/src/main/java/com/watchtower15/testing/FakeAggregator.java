package com.watchtower15.testing;

import com.watchtower15.metrics.Aggregator;
import com.watchtower15.metrics.FlushReport;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** An {@link Aggregator} for tests: it records every write and sends nothing. */
public final class FakeAggregator implements Aggregator {
    private final ConcurrentHashMap<String, AtomicLong> counts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Double> levels = new ConcurrentHashMap<>();

    /** A fake with nothing recorded. */
    public FakeAggregator() {}

    @Override
    public void increment(String key) {
        increment(key, 1);
    }

    @Override
    public void increment(String key, long by) {
        counts.computeIfAbsent(key, k -> new AtomicLong()).addAndGet(by);
    }

    @Override
    public void gauge(String key, double value) {
        levels.put(key, value);
    }

    /** The counts recorded so far, by key. */
    public Map<String, Long> counts() {
        Map<String, Long> out = new TreeMap<>();
        counts.forEach((k, v) -> out.put(k, v.get()));
        return out;
    }

    /** The last level set for each key. */
    public Map<String, Double> levels() {
        return new TreeMap<>(levels);
    }

    /** Fails with an AssertionError unless the key was incremented at least once. */
    public void assertIncremented(String key) {
        if (!counts.containsKey(key)) {
            throw new AssertionError(
                    "expected '" + key + "' to be incremented; counts: " + counts());
        }
    }

    /** Fails with an AssertionError unless the key's count is exactly the amount. */
    public void assertIncremented(String key, long total) {
        AtomicLong count = counts.get(key);
        if (count == null) {
            throw new AssertionError(
                    "expected '" + key + "' to be incremented; counts: " + counts());
        }
        long actual = count.get();
        if (actual != total) {
            throw new AssertionError(
                    "expected '" + key + "' to total " + total + " but it totals " + actual);
        }
    }

    /** Fails with an AssertionError unless a level was set for the key. */
    public void assertGaugeSet(String key) {
        if (!levels.containsKey(key)) {
            throw new AssertionError(
                    "expected a gauge '" + key + "' to be set; levels: " + levels());
        }
    }

    /** Fails with an AssertionError unless the key's last level is the value. */
    public void assertGaugeSet(String key, double value) {
        Double level = levels.get(key);
        if (level == null) {
            throw new AssertionError(
                    "expected a gauge '" + key + "' to be set; levels: " + levels());
        }
        double actual = level;
        if (Double.compare(actual, value) != 0) {
            throw new AssertionError(
                    "expected gauge '" + key + "' to be " + value + " but it is " + actual);
        }
    }

    /** Fails with an AssertionError when anything was recorded. */
    public void assertNothingRecorded() {
        if (!counts.isEmpty() || !levels.isEmpty()) {
            throw new AssertionError(
                    "expected nothing recorded; counts: " + counts() + ", levels: " + levels());
        }
    }

    /** Forgets everything recorded. */
    public void reset() {
        counts.clear();
        levels.clear();
    }

    private static FlushReport report() {
        return FlushReport.of("flushed", null, Map.of(), List.of());
    }

    @Override
    public FlushReport flushClosed() {
        return report();
    }

    @Override
    public FlushReport flush(Duration timeout) {
        return report();
    }

    @Override
    public FlushReport close(Duration timeout) {
        return report();
    }

    @Override
    public void close() {
        // Nothing is held.
    }

    @Override
    public List<String> configProblems() {
        return List.of();
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
