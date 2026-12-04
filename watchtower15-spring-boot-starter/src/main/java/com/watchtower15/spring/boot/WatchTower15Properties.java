package com.watchtower15.spring.boot;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The starter's configuration, all under <code>watchtower15.</code>. An unset credential or URL
 * falls back to its <code>WT15_*</code> variable.
 */
@ConfigurationProperties("watchtower15")
public class WatchTower15Properties {
    private @Nullable String apiKey;
    private @Nullable String metricsToken;
    private @Nullable String logsToken;
    private @Nullable String apiUrl;
    private @Nullable String ingestUrl;
    private @Nullable Duration timeout;
    private @Nullable Duration connectTimeout;
    private @Nullable Integer maxRetries;
    private @Nullable String appInfo;
    private boolean fake;
    private final Metrics metrics = new Metrics();
    private final Logs logs = new Logs();
    private final Micrometer micrometer = new Micrometer();

    /** The API key; the <code>WT15_API_KEY</code> variable when unset. */
    public @Nullable String getApiKey() {
        return apiKey;
    }

    /** The API key. */
    public void setApiKey(@Nullable String apiKey) {
        this.apiKey = apiKey;
    }

    /** The metric source token; the <code>WT15_METRICS_TOKEN</code> variable when unset. */
    public @Nullable String getMetricsToken() {
        return metricsToken;
    }

    /** The metric source token. */
    public void setMetricsToken(@Nullable String metricsToken) {
        this.metricsToken = metricsToken;
    }

    /** The log source token; the <code>WT15_LOGS_TOKEN</code> variable when unset. */
    public @Nullable String getLogsToken() {
        return logsToken;
    }

    /** The log source token. */
    public void setLogsToken(@Nullable String logsToken) {
        this.logsToken = logsToken;
    }

    /** The REST API's base URL; the <code>WT15_API_URL</code> variable when unset. */
    public @Nullable String getApiUrl() {
        return apiUrl;
    }

    /** The REST API's base URL. */
    public void setApiUrl(@Nullable String apiUrl) {
        this.apiUrl = apiUrl;
    }

    /** The ingest API's base URL; the <code>WT15_INGEST_URL</code> variable when unset. */
    public @Nullable String getIngestUrl() {
        return ingestUrl;
    }

    /** The ingest API's base URL. */
    public void setIngestUrl(@Nullable String ingestUrl) {
        this.ingestUrl = ingestUrl;
    }

    /** The timeout of a whole call of the API client. */
    public @Nullable Duration getTimeout() {
        return timeout;
    }

    /** The timeout of a whole call of the API client. */
    public void setTimeout(@Nullable Duration timeout) {
        this.timeout = timeout;
    }

    /** The connect timeout of the API client. */
    public @Nullable Duration getConnectTimeout() {
        return connectTimeout;
    }

    /** The connect timeout of the API client. */
    public void setConnectTimeout(@Nullable Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    /** The retries of a call of the API client. */
    public @Nullable Integer getMaxRetries() {
        return maxRetries;
    }

    /** The retries of a call of the API client. */
    public void setMaxRetries(@Nullable Integer maxRetries) {
        this.maxRetries = maxRetries;
    }

    /** The application, as <code>name/version</code>, appended to the <code>User-Agent</code>. */
    public @Nullable String getAppInfo() {
        return appInfo;
    }

    /** The application, as <code>name/version</code>. */
    public void setAppInfo(@Nullable String appInfo) {
        this.appInfo = appInfo;
    }

    /** Whether the fakes replace the client, the aggregator and the appenders, sending nothing. */
    public boolean isFake() {
        return fake;
    }

    /** Whether the fakes replace the client, the aggregator and the appenders. */
    public void setFake(boolean fake) {
        this.fake = fake;
    }

    /** The aggregator's options. */
    public Metrics getMetrics() {
        return metrics;
    }

    /** The log pipe's options. */
    public Logs getLogs() {
        return logs;
    }

    /** The Micrometer registry's options. */
    public Micrometer getMicrometer() {
        return micrometer;
    }

    /** The aggregator's options. */
    public static class Metrics {
        private boolean enabled = true;
        private final Map<String, String> keys = new LinkedHashMap<>();
        private @Nullable String heartbeat;
        private @Nullable Integer maxBuckets;
        private @Nullable Integer maxRequests;

        /** Whether the aggregator is built when a metrics token is set. */
        public boolean isEnabled() {
            return enabled;
        }

        /** Whether the aggregator is built. */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /** The keys that may be written, each <code>count</code> or <code>level</code>. */
        public Map<String, String> getKeys() {
            return keys;
        }

        /** A count key incremented once a minute while the process lives. */
        public @Nullable String getHeartbeat() {
            return heartbeat;
        }

        /** A count key incremented once a minute. */
        public void setHeartbeat(@Nullable String heartbeat) {
            this.heartbeat = heartbeat;
        }

        /** How many minutes a bucket waits to be sent: 2 to 1,440. */
        public @Nullable Integer getMaxBuckets() {
            return maxBuckets;
        }

        /** How many minutes a bucket waits to be sent. */
        public void setMaxBuckets(@Nullable Integer maxBuckets) {
            this.maxBuckets = maxBuckets;
        }

        /** The most requests one flush makes: 1 to 60. */
        public @Nullable Integer getMaxRequests() {
            return maxRequests;
        }

        /** The most requests one flush makes. */
        public void setMaxRequests(@Nullable Integer maxRequests) {
            this.maxRequests = maxRequests;
        }
    }

    /** The log pipe's options. */
    public static class Logs {
        private boolean enabled = true;
        private @Nullable String level;
        private @Nullable String stream;
        private @Nullable Integer queueCapacity;
        private @Nullable Duration flushInterval;

        /** Whether the log pipe is built when a logs token is set. */
        public boolean isEnabled() {
            return enabled;
        }

        /** Whether the log pipe is built. */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /** The lowest level shipped. */
        public @Nullable String getLevel() {
            return level;
        }

        /** The lowest level shipped. */
        public void setLevel(@Nullable String level) {
            this.level = level;
        }

        /**
         * The stream name; <code>spring.application.name</code> when it is valid and this is unset.
         */
        public @Nullable String getStream() {
            return stream;
        }

        /** The stream name. */
        public void setStream(@Nullable String stream) {
            this.stream = stream;
        }

        /** How many lines wait in the pipe's queue. */
        public @Nullable Integer getQueueCapacity() {
            return queueCapacity;
        }

        /** How many lines wait in the pipe's queue. */
        public void setQueueCapacity(@Nullable Integer queueCapacity) {
            this.queueCapacity = queueCapacity;
        }

        /** How often the pipe sends: 1 to 60 seconds. */
        public @Nullable Duration getFlushInterval() {
            return flushInterval;
        }

        /** How often the pipe sends. */
        public void setFlushInterval(@Nullable Duration flushInterval) {
            this.flushInterval = flushInterval;
        }
    }

    /** The Micrometer registry's options. */
    public static class Micrometer {
        private boolean enabled = true;
        private final List<Meter> meters = new ArrayList<>();

        /** Whether the registry is built when a meter is selected. */
        public boolean isEnabled() {
            return enabled;
        }

        /** Whether the registry is built. */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /** The meters the registry sends; with none, no registry is registered. */
        public List<Meter> getMeters() {
            return meters;
        }
    }

    /** One selected meter. */
    public static class Meter {
        private @Nullable String name;
        private @Nullable String key;
        private final Map<String, String> tags = new LinkedHashMap<>();
        private final List<String> statistics = new ArrayList<>();

        /** The meter's name. */
        public @Nullable String getName() {
            return name;
        }

        /** The meter's name. */
        public void setName(@Nullable String name) {
            this.name = name;
        }

        /**
         * The key it is sent under; the name with other characters made <code>_</code> when unset.
         */
        public @Nullable String getKey() {
            return key;
        }

        /** The key it is sent under. */
        public void setKey(@Nullable String key) {
            this.key = key;
        }

        /** Tags a series must carry, each with exactly its value. */
        public Map<String, String> getTags() {
            return tags;
        }

        /** The statistics to send: count, sum, mean, max, active, duration. */
        public List<String> getStatistics() {
            return statistics;
        }
    }
}
