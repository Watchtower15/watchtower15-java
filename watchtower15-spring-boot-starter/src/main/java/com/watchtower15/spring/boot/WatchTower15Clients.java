package com.watchtower15.spring.boot;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.http.HttpTransport;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.env.Environment;

/**
 * The starter's three clients, each holding only its own credential and all sending through one
 * transport: a malformed credential or URL disables only what needs it, with one WARN naming the
 * property, and never stops the application.
 */
final class WatchTower15Clients implements AutoCloseable {
    private static final Log LOG = LogFactory.getLog(WatchTower15Clients.class);
    private static final Map<String, String> PROPERTIES =
            Map.of(
                    "apiKey", "watchtower15.api-key",
                    "metricsToken", "watchtower15.metrics-token",
                    "logsToken", "watchtower15.logs-token",
                    "apiUrl", "watchtower15.api-url",
                    "ingestUrl", "watchtower15.ingest-url",
                    "timeout", "watchtower15.timeout",
                    "connectTimeout", "watchtower15.connect-timeout",
                    "maxRetries", "watchtower15.max-retries",
                    "appInfo", "watchtower15.app-info");

    private final WatchTower15Client api;
    private final @Nullable WatchTower15Client metrics;
    private final @Nullable WatchTower15Client logs;

    WatchTower15Clients(
            WatchTower15Properties properties, Environment environment, HttpTransport transport) {
        this.api = apiClient(properties, environment, transport);
        this.metrics = metricsClient(properties, environment, transport);
        this.logs = logsClient(properties, environment, transport);
    }

    /** The client that holds the API key; never null, and its calls throw when it is unusable. */
    WatchTower15Client api() {
        return api;
    }

    /** The client that holds the metrics token, or null when none is set or it is malformed. */
    @Nullable WatchTower15Client metrics() {
        return metrics;
    }

    /** The client that holds the logs token, or null when none is set or it is malformed. */
    @Nullable WatchTower15Client logs() {
        return logs;
    }

    @Override
    public void close() {
        api.close();
        if (metrics != null) {
            metrics.close();
        }
        if (logs != null) {
            logs.close();
        }
    }

    private static @Nullable String setting(
            @Nullable String property, Environment environment, String variable) {
        if (property != null && !property.isBlank()) {
            return property.strip();
        }
        String fromEnvironment = environment.getProperty(variable);
        return fromEnvironment == null || fromEnvironment.isBlank()
                ? null
                : fromEnvironment.strip();
    }

    private static WatchTower15Client apiClient(
            WatchTower15Properties p, Environment environment, HttpTransport transport) {
        String key = setting(p.getApiKey(), environment, "WT15_API_KEY");
        if (key == null) {
            return UnusableClient.of(
                    "no API key is set: set watchtower15.api-key or the WT15_API_KEY variable");
        }
        try {
            WatchTower15Client.Builder builder = common(p, transport).apiKey(key);
            String url = setting(p.getApiUrl(), environment, "WT15_API_URL");
            if (url != null) {
                builder.apiUrl(url);
            }
            if (p.getTimeout() != null) {
                builder.timeout(p.getTimeout());
            }
            if (p.getConnectTimeout() != null) {
                builder.connectTimeout(p.getConnectTimeout());
            }
            if (p.getMaxRetries() != null) {
                builder.maxRetries(p.getMaxRetries());
            }
            return builder.build();
        } catch (ConfigurationException e) {
            String property = property(e);
            warn("the API client is disabled", property, e);
            return UnusableClient.of(
                    property
                            + " is not usable: "
                            + e.getMessage()
                            + "; every call of the API client fails until it is fixed");
        }
    }

    private static @Nullable WatchTower15Client metricsClient(
            WatchTower15Properties p, Environment environment, HttpTransport transport) {
        String token = setting(p.getMetricsToken(), environment, "WT15_METRICS_TOKEN");
        if (token == null) {
            return null;
        }
        try {
            WatchTower15Client.Builder builder = common(p, transport).metricsToken(token);
            String url = setting(p.getIngestUrl(), environment, "WT15_INGEST_URL");
            if (url != null) {
                builder.ingestUrl(url);
            }
            return builder.build();
        } catch (ConfigurationException e) {
            warn("the metrics pipe is disabled", property(e), e);
            return null;
        }
    }

    private static @Nullable WatchTower15Client logsClient(
            WatchTower15Properties p, Environment environment, HttpTransport transport) {
        String token = setting(p.getLogsToken(), environment, "WT15_LOGS_TOKEN");
        if (token == null) {
            return null;
        }
        try {
            WatchTower15Client.Builder builder = common(p, transport).logsToken(token);
            String url = setting(p.getIngestUrl(), environment, "WT15_INGEST_URL");
            if (url != null) {
                builder.ingestUrl(url);
            }
            return builder.build();
        } catch (ConfigurationException e) {
            warn("the logs pipe is disabled", property(e), e);
            return null;
        }
    }

    private static WatchTower15Client.Builder common(
            WatchTower15Properties p, HttpTransport transport) {
        WatchTower15Client.Builder builder =
                WatchTower15Client.builder()
                        .transport(transport)
                        .framework("spring-boot", SpringBootVersion.getVersion());
        if (p.getAppInfo() != null && !p.getAppInfo().isBlank()) {
            builder.appInfo(p.getAppInfo());
        }
        return builder;
    }

    /**
     * The property an exception of the builder is about, from the option its message begins with.
     */
    private static String property(ConfigurationException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        int end = 0;
        while (end < message.length() && Character.isLetterOrDigit(message.charAt(end))) {
            end++;
        }
        String option = message.substring(0, end);
        String property = PROPERTIES.get(option);
        return property != null ? property : "a watchtower15 property";
    }

    private static void warn(String what, String property, ConfigurationException e) {
        LOG.warn("WatchTower15: " + what + ", " + property + " is not usable: " + e.getMessage());
    }

    /** Whether a string is a metric key's allowed type name. */
    static boolean isCountOrLevel(String value) {
        return "count".equals(value) || "level".equals(value);
    }

    /**
     * The default stream: <code>spring.application.name</code> when it matches ingest's pattern.
     */
    static @Nullable String applicationStream(Environment environment) {
        String name = environment.getProperty("spring.application.name");
        if (name != null && name.matches("[A-Za-z0-9._/@:+-]{1,255}")) {
            return name;
        }
        return null;
    }
}
