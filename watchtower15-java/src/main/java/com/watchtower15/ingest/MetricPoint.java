package com.watchtower15.ingest;

import com.watchtower15.api.models.MetricType;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One metric point. A point names its metric by key, or by uuid; a point for a key that does not
 * exist yet needs a type. <code>push</code> checks all of it and names the index of a point it
 * refuses.
 */
public final class MetricPoint {
    private final @Nullable String metric;
    private final @Nullable String metricUuid;
    private final double value;
    private final boolean integral;
    private final @Nullable MetricType metricType;
    private final @Nullable Instant recordedAt;

    private MetricPoint(Builder b) {
        this.metric = b.metric;
        this.metricUuid = b.metricUuid;
        this.value = b.value;
        this.integral = b.integral;
        this.metricType = b.metricType;
        this.recordedAt = b.recordedAt;
    }

    /** A point of a count metric: how many occurrences it represents. */
    public static MetricPoint count(String key, double value) {
        return builder().metric(key).value(value).metricType(MetricType.COUNT).build();
    }

    /** A point of a count metric given as a whole number. */
    public static MetricPoint count(String key, long value) {
        return builder().metric(key).value(value).metricType(MetricType.COUNT).build();
    }

    /** A point of a level metric: a measurement. */
    public static MetricPoint level(String key, double value) {
        return builder().metric(key).value(value).metricType(MetricType.LEVEL).build();
    }

    /** A new builder. */
    public static Builder builder() {
        return new Builder();
    }

    /** A builder holding this point. */
    public Builder toBuilder() {
        Builder b = new Builder();
        b.metric = metric;
        b.metricUuid = metricUuid;
        b.value = value;
        b.integral = integral;
        b.metricType = metricType;
        b.recordedAt = recordedAt;
        return b;
    }

    /** The metric's key. */
    public @Nullable String metric() {
        return metric;
    }

    /** The metric's uuid, instead of its key. */
    public @Nullable String metricUuid() {
        return metricUuid;
    }

    /** The value. */
    public double value() {
        return value;
    }

    /** Whether the value was given as a whole number and is written without a fraction. */
    public boolean isIntegral() {
        return integral;
    }

    /** The type a new metric is created as. */
    public @Nullable MetricType metricType() {
        return metricType;
    }

    /** When the value was measured; the server's clock when null. */
    public @Nullable Instant recordedAt() {
        return recordedAt;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof MetricPoint o
                && Objects.equals(metric, o.metric)
                && Objects.equals(metricUuid, o.metricUuid)
                && Double.compare(value, o.value) == 0
                && integral == o.integral
                && Objects.equals(metricType, o.metricType)
                && Objects.equals(recordedAt, o.recordedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(metric, metricUuid, value, integral, metricType, recordedAt);
    }

    @Override
    public String toString() {
        return "MetricPoint{metric="
                + metric
                + ", metricUuid="
                + metricUuid
                + ", value="
                + value
                + ", metricType="
                + metricType
                + ", recordedAt="
                + recordedAt
                + "}";
    }

    /** Builds a MetricPoint. */
    public static final class Builder {
        private @Nullable String metric;
        private @Nullable String metricUuid;
        private double value;
        private boolean integral;
        private @Nullable MetricType metricType;
        private @Nullable Instant recordedAt;

        private Builder() {}

        /** The metric's key: <code>A-Z a-z 0-9 . _ -</code>, up to 100 characters. */
        public Builder metric(@Nullable String metric) {
            this.metric = metric;
            return this;
        }

        /** The metric's uuid, instead of its key. */
        public Builder metricUuid(@Nullable String metricUuid) {
            this.metricUuid = metricUuid;
            return this;
        }

        /** The value: finite; a count cannot be negative. */
        public Builder value(double value) {
            this.value = value;
            this.integral = false;
            return this;
        }

        /** A whole-number value, written without a fraction. */
        public Builder value(long value) {
            this.value = value;
            this.integral = true;
            return this;
        }

        /** The type a new metric is created as. */
        public Builder metricType(@Nullable MetricType metricType) {
            this.metricType = metricType;
            return this;
        }

        /** When the value was measured. */
        public Builder recordedAt(@Nullable Instant recordedAt) {
            this.recordedAt = recordedAt;
            return this;
        }

        /** Builds the point. */
        public MetricPoint build() {
            return new MetricPoint(this);
        }
    }
}
