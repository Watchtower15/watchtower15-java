package com.watchtower15.metrics;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.internal.metrics.DefaultAggregator;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Counts and gauges kept in memory by the minute and pushed by a background thread: a write never
 * throws and never sends from the calling thread.
 */
public interface Aggregator extends AutoCloseable {
    /** A builder over the client whose metric token and URL the aggregator sends with. */
    static Builder builder(WatchTower15Client client) {
        return new Builder(client);
    }

    /** Adds one to a count. */
    void increment(String key);

    /** Adds to a count; a negative amount is refused and counted, never thrown. */
    void increment(String key, long by);

    /** Sets a level for the current minute; the last value of the minute is sent. */
    void gauge(String key, double value);

    /**
     * Sends the closed minutes now, as a tick would: for an aggregator built with <code>
     * manualFlush(true)</code>, which has no thread.
     */
    FlushReport flushClosed();

    /**
     * A tick, then the open minute frozen as a delta under its own key and removed, all sent within
     * the timeout. Repeatable: nothing is counted twice.
     */
    FlushReport flush(Duration timeout);

    /**
     * As flush, once, and then the aggregator is finished; a second close returns the first's
     * report.
     */
    FlushReport close(Duration timeout);

    /** Closes with the builder's <code>shutdownTimeout</code>. */
    @Override
    void close();

    /** What the builder set aside, each option named. */
    List<String> configProblems();

    /** Whether the aggregator records anything. */
    boolean isEnabled();

    /** Builds an aggregator. */
    final class Builder {
        private final WatchTower15Client client;
        private @Nullable Map<String, MetricType> allowList;
        private @Nullable String heartbeat;
        private boolean enabled = true;
        private int maxBuckets = 60;
        private int maxRequests = 10;
        private Duration timeout = Duration.ofSeconds(3);
        private Duration connectTimeout = Duration.ofSeconds(1);
        private boolean shutdownHook = true;
        private Duration shutdownTimeout = Duration.ofSeconds(5);
        private boolean manualFlush;

        Builder(WatchTower15Client client) {
            this.client = client;
        }

        /** The keys that may be written, each with its type; any other is refused and counted. */
        public Builder allowList(Map<String, MetricType> allowList) {
            this.allowList = allowList;
            return this;
        }

        /** A count key incremented once a minute while the process lives. */
        public Builder heartbeat(@Nullable String key) {
            this.heartbeat = key;
            return this;
        }

        /** Whether anything is recorded; false makes every call a no-op. */
        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        /** How many minutes a bucket waits to be sent before it is dropped: 2 to 1,440. */
        public Builder maxBuckets(int maxBuckets) {
            this.maxBuckets = maxBuckets;
            return this;
        }

        /** The most requests one run makes: 1 to 60. */
        public Builder maxRequests(int maxRequests) {
            this.maxRequests = maxRequests;
            return this;
        }

        /** The timeout of one request: 0.5 to 10 seconds. */
        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        /** The connect timeout of one request: 0.1 second to the timeout. */
        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
            return this;
        }

        /** Whether a JVM shutdown hook makes the final flush (default true). */
        public Builder shutdownHook(boolean shutdownHook) {
            this.shutdownHook = shutdownHook;
            return this;
        }

        /** How long the shutdown hook and <code>close()</code> wait: default 5 seconds. */
        public Builder shutdownTimeout(Duration shutdownTimeout) {
            this.shutdownTimeout = shutdownTimeout;
            return this;
        }

        /**
         * No thread and no hook: the minutes wait for <code>flushClosed()</code> or a final flush.
         * For AWS Lambda and other serverless runtimes.
         */
        public Builder manualFlush(boolean manualFlush) {
            this.manualFlush = manualFlush;
            return this;
        }

        /** Builds the aggregator; it starts no thread until the first write. */
        public Aggregator build() {
            return new DefaultAggregator(
                    client,
                    allowList,
                    heartbeat,
                    enabled,
                    maxBuckets,
                    maxRequests,
                    timeout,
                    connectTimeout,
                    shutdownHook,
                    shutdownTimeout,
                    manualFlush);
        }
    }
}
