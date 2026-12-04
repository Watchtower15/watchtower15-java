package com.watchtower15.ingest;

import java.util.List;

/** The source's metrics, their status and the organisation's allowance: a read-only call. */
public final class MetricSourceListing {
    private final List<SourceMetric> metrics;
    private final long maxMetrics;
    private final long used;

    /** A listing the SDK read from an answer. */
    public MetricSourceListing(List<SourceMetric> metrics, long maxMetrics, long used) {
        this.metrics = List.copyOf(metrics);
        this.maxMetrics = maxMetrics;
        this.used = used;
    }

    /** The source's metrics, deleted ones included, sorted by key. */
    public List<SourceMetric> metrics() {
        return metrics;
    }

    /** The most metrics the organisation may have across all its sources. */
    public long maxMetrics() {
        return maxMetrics;
    }

    /** The metrics it has now across all its sources. */
    public long used() {
        return used;
    }

    @Override
    public String toString() {
        return "MetricSourceListing{metrics="
                + metrics.size()
                + ", used="
                + used
                + "/"
                + maxMetrics
                + "}";
    }
}
