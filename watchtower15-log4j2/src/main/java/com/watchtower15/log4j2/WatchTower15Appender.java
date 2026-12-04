package com.watchtower15.log4j2;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.WatchTower15Exception;
import com.watchtower15.ingest.LogLine;
import com.watchtower15.logs.LogShipper;
import java.io.Serializable;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Core;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.config.plugins.Plugin;
import org.apache.logging.log4j.core.config.plugins.PluginBuilderAttribute;
import org.apache.logging.log4j.core.config.plugins.PluginBuilderFactory;
import org.apache.logging.log4j.core.layout.AbstractStringLayout;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.apache.logging.log4j.status.StatusLogger;
import org.jspecify.annotations.Nullable;

/**
 * Ships Log4j 2 events to WatchTower15 through a {@link LogShipper}: it formats the event on the
 * logging thread, since Log4j reuses its event objects, and only offers the line.
 *
 * <p>The pipe is one of two: a {@link LogShipper} given to the builder with {@code setLogShipper},
 * which the appender uses as it is and never closes, or one the appender builds from its own
 * attributes and the {@code WT15_LOGS_TOKEN} and {@code WT15_INGEST_URL} variables, and closes when
 * it stops.
 */
@Plugin(
        name = "WatchTower15",
        category = Core.CATEGORY_NAME,
        elementType = Appender.ELEMENT_TYPE,
        printObject = true)
public final class WatchTower15Appender extends AbstractAppender {
    private static final String OWN_PACKAGE = "com.watchtower15";
    private static final String SHIPPER_THREAD = "watchtower15-logs-shipper";
    private static final String DEFAULT_PATTERN = "%c - %m%n%throwable";

    /** Reads an environment variable: a seam that a test replaces. */
    interface Env {
        @Nullable String get(String name);
    }

    static volatile Env env = System::getenv;

    private final LogShipper shipper;
    private final @Nullable WatchTower15Client ownClient;
    private final boolean ownsShipper;
    private final Duration shutdownTimeout;
    private final AtomicLong swallowed = new AtomicLong();

    private WatchTower15Appender(
            String name,
            @Nullable Filter filter,
            Layout<? extends Serializable> layout,
            boolean ignoreExceptions,
            LogShipper shipper,
            @Nullable WatchTower15Client ownClient,
            boolean ownsShipper,
            Duration shutdownTimeout) {
        super(name, filter, layout, ignoreExceptions, Property.EMPTY_ARRAY);
        this.shipper = shipper;
        this.ownClient = ownClient;
        this.ownsShipper = ownsShipper;
        this.shutdownTimeout = shutdownTimeout;
    }

    /** The builder Log4j calls for the plugin and a caller uses in code. */
    @PluginBuilderFactory
    public static Builder newBuilder() {
        return new Builder();
    }

    @Override
    public void append(LogEvent event) {
        try {
            String logger = event.getLoggerName();
            if (logger != null
                    && (logger.equals(OWN_PACKAGE) || logger.startsWith(OWN_PACKAGE + "."))) {
                return;
            }
            if (SHIPPER_THREAD.equals(event.getThreadName())) {
                return;
            }
            Layout<? extends Serializable> layout = getLayout();
            Charset charset =
                    layout instanceof AbstractStringLayout string
                            ? string.getCharset()
                            : StandardCharsets.UTF_8;
            String text = new String(layout.toByteArray(event), charset);
            int end = text.length();
            while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
                end--;
            }
            if (end == 0) {
                return;
            }
            shipper.offer(
                    LogLine.builder()
                            .message(text.substring(0, end))
                            .loggedAt(Instant.ofEpochMilli(event.getTimeMillis()))
                            .logLevel(level(event.getLevel()))
                            .build());
        } catch (Throwable e) {
            swallowed.incrementAndGet();
        }
    }

    private static String level(@Nullable Level level) {
        if (level == null) {
            return "info";
        }
        int v = level.intLevel();
        if (v <= Level.FATAL.intLevel()) {
            return "critical";
        }
        if (v <= Level.ERROR.intLevel()) {
            return "error";
        }
        if (v <= Level.WARN.intLevel()) {
            return "warning";
        }
        if (v <= Level.INFO.intLevel()) {
            return "info";
        }
        return "debug";
    }

    /** How many events failed inside <code>append()</code> and were swallowed. */
    long swallowed() {
        return swallowed.get();
    }

    @Override
    public boolean stop(long timeout, TimeUnit timeUnit) {
        setStopping();
        boolean stopped = super.stop(timeout, timeUnit, false);
        try {
            if (ownsShipper) {
                shipper.close(shutdownTimeout);
            }
        } catch (RuntimeException e) {
            // Stopping never throws.
        }
        try {
            if (ownClient != null) {
                ownClient.close();
            }
        } catch (RuntimeException e) {
            // Stopping never throws.
        }
        setStopped();
        return stopped;
    }

    /** Builds the appender. */
    public static final class Builder extends AbstractAppender.Builder<Builder>
            implements org.apache.logging.log4j.core.util.Builder<WatchTower15Appender> {
        @PluginBuilderAttribute(sensitive = true)
        private @Nullable String logsToken;

        @PluginBuilderAttribute private @Nullable String ingestUrl;
        @PluginBuilderAttribute private @Nullable String stream;
        @PluginBuilderAttribute private int queueCapacity = 10_000;
        @PluginBuilderAttribute private int flushIntervalSeconds = 5;
        @PluginBuilderAttribute private int shutdownTimeoutSeconds = 3;
        private @Nullable LogShipper logShipper;

        Builder() {}

        /** The logs source token; the <code>WT15_LOGS_TOKEN</code> variable when left out. */
        public Builder setLogsToken(@Nullable String logsToken) {
            this.logsToken = logsToken;
            return this;
        }

        /**
         * The ingest API's base URL; <code>WT15_INGEST_URL</code>, else the default, when left out.
         */
        public Builder setIngestUrl(@Nullable String ingestUrl) {
            this.ingestUrl = ingestUrl;
            return this;
        }

        /** The stream name of every line: <code>[A-Za-z0-9._/@:+-]{1,255}</code>. */
        public Builder setStream(@Nullable String stream) {
            this.stream = stream;
            return this;
        }

        /** How many lines wait, for a pipe the appender builds. */
        public Builder setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
            return this;
        }

        /** Seconds between sends, 1 to 60, for a pipe the appender builds. */
        public Builder setFlushIntervalSeconds(int flushIntervalSeconds) {
            this.flushIntervalSeconds = flushIntervalSeconds;
            return this;
        }

        /** Seconds a stop waits to send what is queued, for a pipe the appender builds. */
        public Builder setShutdownTimeoutSeconds(int shutdownTimeoutSeconds) {
            this.shutdownTimeoutSeconds = shutdownTimeoutSeconds;
            return this;
        }

        /**
         * A pipe to offer lines to. The appender never closes it, and its <code>logsToken</code>,
         * <code>ingestUrl</code>, <code>stream</code> and queue attributes are not used.
         */
        public Builder setLogShipper(@Nullable LogShipper logShipper) {
            this.logShipper = logShipper;
            return this;
        }

        @Override
        public @Nullable WatchTower15Appender build() {
            String name = getName();
            if (name == null) {
                StatusLogger.getLogger().error("WatchTower15 appender has no name");
                return null;
            }
            Layout<? extends Serializable> layout = getLayout();
            if (layout == null) {
                layout = defaultLayout();
            }
            Duration shutdown = Duration.ofSeconds(shutdownTimeoutSeconds);
            if (logShipper != null) {
                return new WatchTower15Appender(
                        name,
                        getFilter(),
                        layout,
                        isIgnoreExceptions(),
                        logShipper,
                        null,
                        false,
                        shutdown);
            }
            String token = firstSet(logsToken, env.get("WT15_LOGS_TOKEN"));
            if (token == null) {
                StatusLogger.getLogger()
                        .error(
                                "WatchTower15 appender '{}' has no logsToken: set its logsToken"
                                        + " attribute or the WT15_LOGS_TOKEN variable",
                                name);
                return null;
            }
            String url = firstSet(ingestUrl, env.get("WT15_INGEST_URL"));
            WatchTower15Client client = null;
            try {
                WatchTower15Client.Builder builder = WatchTower15Client.builder().logsToken(token);
                if (url != null) {
                    builder.ingestUrl(url);
                }
                client = builder.build();
                LogShipper pipe =
                        LogShipper.builder(client).stream(stream)
                                .queueCapacity(queueCapacity)
                                .flushInterval(Duration.ofSeconds(flushIntervalSeconds))
                                .shutdownTimeout(shutdown)
                                .build();
                return new WatchTower15Appender(
                        name,
                        getFilter(),
                        layout,
                        isIgnoreExceptions(),
                        pipe,
                        client,
                        true,
                        shutdown);
            } catch (WatchTower15Exception e) {
                if (client != null) {
                    client.close();
                }
                StatusLogger.getLogger()
                        .error(
                                "WatchTower15 appender '{}' did not start: {} (logsToken, ingestUrl,"
                                        + " WT15_LOGS_TOKEN and WT15_INGEST_URL are the options)",
                                name,
                                e.getMessage());
                return null;
            }
        }

        // The pattern setters exist from 2.26 only; the deprecated ones reach both supported lines.
        @SuppressWarnings("deprecation")
        private static Layout<? extends Serializable> defaultLayout() {
            return PatternLayout.newBuilder()
                    .withPattern(DEFAULT_PATTERN)
                    .withCharset(StandardCharsets.UTF_8)
                    .build();
        }

        private static @Nullable String firstSet(
                @Nullable String attribute, @Nullable String variable) {
            if (attribute != null && !attribute.isBlank()) {
                return attribute.strip();
            }
            if (variable != null && !variable.isBlank()) {
                return variable.strip();
            }
            return null;
        }
    }
}
