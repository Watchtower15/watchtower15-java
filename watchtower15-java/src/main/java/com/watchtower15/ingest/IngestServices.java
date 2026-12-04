package com.watchtower15.ingest;

/** The ingest side of a client: <code>metrics()</code> and <code>logs()</code>. */
public final class IngestServices {
    private final MetricsPublisher metrics;
    private final LogsPublisher logs;

    /** The services of a client; the client makes them. */
    public IngestServices(MetricsPublisher metrics, LogsPublisher logs) {
        this.metrics = metrics;
        this.logs = logs;
    }

    /** The metric publisher. */
    public MetricsPublisher metrics() {
        return metrics;
    }

    /** The log publisher. */
    public LogsPublisher logs() {
        return logs;
    }
}
