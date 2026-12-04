package com.watchtower15.metrics;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** What one flush did: counts and reasons only, never a value, a token or a body. */
public final class FlushReport {
    private final String status;
    private final int bucketsSent;
    private final int bucketsEmpty;
    private final int bucketsDropped;
    private final int chunksDropped;
    private final int requests;
    private final long points;
    private final Map<String, Long> rejected;
    private final @Nullable String stopReason;
    private final Map<String, Long> errors;
    private final List<String> configProblems;
    private final boolean heartbeatAdded;

    /** A report the aggregator built. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public FlushReport(
            String status,
            int bucketsSent,
            int bucketsEmpty,
            int bucketsDropped,
            int chunksDropped,
            int requests,
            long points,
            Map<String, Long> rejected,
            @Nullable String stopReason,
            Map<String, Long> errors,
            List<String> configProblems,
            boolean heartbeatAdded) {
        this.status = status;
        this.bucketsSent = bucketsSent;
        this.bucketsEmpty = bucketsEmpty;
        this.bucketsDropped = bucketsDropped;
        this.chunksDropped = chunksDropped;
        this.requests = requests;
        this.points = points;
        this.rejected = Collections.unmodifiableMap(new LinkedHashMap<>(rejected));
        this.stopReason = stopReason;
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
        this.configProblems = List.copyOf(configProblems);
        this.heartbeatAdded = heartbeatAdded;
    }

    /**
     * A report of a run that did nothing: <code>disabled</code>, <code>locked</code> or <code>
     * timeout</code>.
     */
    public static FlushReport of(
            String status,
            @Nullable String stopReason,
            Map<String, Long> errors,
            List<String> configProblems) {
        return new FlushReport(
                status, 0, 0, 0, 0, 0, 0, Map.of(), stopReason, errors, configProblems, false);
    }

    /**
     * <code>flushed</code>, <code>locked</code> (another run held the lock), <code>disabled</code>
     * or <code>timeout</code>.
     */
    public String status() {
        return status;
    }

    /** Buckets whose every chunk was sent or dropped as refused. */
    public int bucketsSent() {
        return bucketsSent;
    }

    /** Buckets that held nothing to send. */
    public int bucketsEmpty() {
        return bucketsEmpty;
    }

    /** Buckets dropped because they were older than <code>maxBuckets</code> minutes. */
    public int bucketsDropped() {
        return bucketsDropped;
    }

    /** Chunks the server refused with a 4xx, which no resend would change. */
    public int chunksDropped() {
        return chunksDropped;
    }

    /** The requests made. */
    public int requests() {
        return requests;
    }

    /** The points the server read. */
    public long points() {
        return points;
    }

    /** How many points each reason refused, for the reasons that happened. */
    public Map<String, Long> rejected() {
        return rejected;
    }

    /** Why the run stopped early, when it did. */
    public Optional<String> stopReason() {
        return Optional.ofNullable(stopReason);
    }

    /** The error counters since the last report. */
    public Map<String, Long> errors() {
        return errors;
    }

    /** The options the builder set aside. */
    public List<String> configProblems() {
        return configProblems;
    }

    /** Whether this run added the heartbeat. */
    public boolean heartbeatAdded() {
        return heartbeatAdded;
    }

    @Override
    public String toString() {
        return "FlushReport{status="
                + status
                + ", bucketsSent="
                + bucketsSent
                + ", requests="
                + requests
                + ", points="
                + points
                + ", stopReason="
                + stopReason
                + ", errors="
                + errors
                + "}";
    }
}
