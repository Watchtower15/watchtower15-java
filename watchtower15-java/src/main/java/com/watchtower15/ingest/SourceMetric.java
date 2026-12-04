package com.watchtower15.ingest;

/** One metric of a source, as <code>list()</code> reports it. */
public final class SourceMetric {
    private final String uuid;
    private final String key;
    private final String type;
    private final String status;

    /** A metric the SDK read from an answer. */
    public SourceMetric(String uuid, String key, String type, String status) {
        this.uuid = uuid;
        this.key = key;
        this.type = type;
        this.status = status;
    }

    /** The metric's uuid, which a point may send as its <code>metricUuid</code>. */
    public String uuid() {
        return uuid;
    }

    /** The metric's key. */
    public String key() {
        return key;
    }

    /** <code>count</code> or <code>level</code>. */
    public String type() {
        return type;
    }

    /**
     * <code>active</code>, <code>pending</code>, <code>deactivated</code> or <code>deleted</code>.
     */
    public String status() {
        return status;
    }

    @Override
    public String toString() {
        return "SourceMetric{key=" + key + ", type=" + type + ", status=" + status + "}";
    }
}
