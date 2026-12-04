package com.watchtower15.logback;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import ch.qos.logback.core.encoder.Encoder;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.WatchTower15Exception;
import com.watchtower15.ingest.LogLine;
import com.watchtower15.logs.LogShipper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;

/**
 * Ships Logback events to WatchTower15 through a {@link LogShipper}: it formats the event on the
 * logging thread and only offers the line, so logging never blocks and never fails.
 *
 * <p>The pipe is one of two: a {@link LogShipper} given with {@link #setLogShipper}, which the
 * appender uses as it is and never closes, or one the appender builds from its own attributes and
 * the <code>WT15_LOGS_TOKEN</code> and <code>WT15_INGEST_URL</code> variables, and closes at <code>
 * stop()</code>.
 */
public final class WatchTower15Appender extends UnsynchronizedAppenderBase<ILoggingEvent> {
    private static final String OWN_PACKAGE = "com.watchtower15";
    private static final String SHIPPER_THREAD = "watchtower15-logs-shipper";
    private static final String DEFAULT_PATTERN = "%logger - %msg%n%rootException";

    /** Reads an environment variable: a seam that a test replaces. */
    interface Env {
        @Nullable String get(String name);
    }

    static volatile Env env = System::getenv;

    private @Nullable Encoder<ILoggingEvent> encoder;
    private @Nullable String logsToken;
    private @Nullable String ingestUrl;
    private @Nullable String stream;
    private int queueCapacity = 10_000;
    private int flushIntervalSeconds = 5;
    private int shutdownTimeoutSeconds = 3;
    private @Nullable LogShipper given;
    private @Nullable LogShipper shipper;
    private @Nullable WatchTower15Client ownClient;
    private final AtomicLong swallowed = new AtomicLong();

    /** The constructor Logback calls when it reads <code>logback.xml</code>. */
    public WatchTower15Appender() {}

    /**
     * The encoder that formats an event; default pattern <code>%logger - %msg%n%rootException
     * </code>.
     */
    public void setEncoder(Encoder<ILoggingEvent> encoder) {
        this.encoder = encoder;
    }

    /** The logs source token; the <code>WT15_LOGS_TOKEN</code> variable when left out. */
    public void setLogsToken(String logsToken) {
        this.logsToken = logsToken;
    }

    /** The ingest API's base URL; <code>WT15_INGEST_URL</code>, else the default, when left out. */
    public void setIngestUrl(String ingestUrl) {
        this.ingestUrl = ingestUrl;
    }

    /** The stream name of every line: <code>[A-Za-z0-9._/@:+-]{1,255}</code>. */
    public void setStream(String stream) {
        this.stream = stream;
    }

    /** How many lines wait, for a pipe the appender builds. */
    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }

    /** Seconds between sends, 1 to 60, for a pipe the appender builds. */
    public void setFlushIntervalSeconds(int flushIntervalSeconds) {
        this.flushIntervalSeconds = flushIntervalSeconds;
    }

    /** Seconds <code>stop()</code> waits to send what is queued, for a pipe the appender builds. */
    public void setShutdownTimeoutSeconds(int shutdownTimeoutSeconds) {
        this.shutdownTimeoutSeconds = shutdownTimeoutSeconds;
    }

    /**
     * A pipe to offer lines to, before <code>start()</code>. The appender never closes it, and its
     * <code>logsToken</code>, <code>ingestUrl</code>, <code>stream</code> and queue attributes are
     * not used.
     */
    public void setLogShipper(LogShipper logShipper) {
        this.given = logShipper;
    }

    @Override
    public void start() {
        if (isStarted()) {
            return;
        }
        try {
            Encoder<ILoggingEvent> enc = encoder;
            if (enc == null) {
                PatternLayoutEncoder pattern = new PatternLayoutEncoder();
                pattern.setContext(getContext());
                pattern.setPattern(DEFAULT_PATTERN);
                pattern.setCharset(StandardCharsets.UTF_8);
                pattern.start();
                enc = pattern;
                encoder = pattern;
            }
            if (!enc.isStarted()) {
                enc.start();
            }
            if (given != null) {
                shipper = given;
            } else if (!build()) {
                return;
            }
            super.start();
        } catch (RuntimeException e) {
            addError("WatchTower15 appender '" + getName() + "' did not start: " + describe(e));
        }
    }

    private boolean build() {
        String token = firstSet(logsToken, env.get("WT15_LOGS_TOKEN"));
        if (token == null) {
            addError(
                    "WatchTower15 appender '"
                            + getName()
                            + "' has no logsToken: set its logsToken attribute or the"
                            + " WT15_LOGS_TOKEN variable");
            return false;
        }
        String url = firstSet(ingestUrl, env.get("WT15_INGEST_URL"));
        WatchTower15Client client = null;
        try {
            WatchTower15Client.Builder builder = WatchTower15Client.builder().logsToken(token);
            if (url != null) {
                builder.ingestUrl(url);
            }
            client = builder.build();
            LogShipper.Builder pipe =
                    LogShipper.builder(client).stream(stream)
                            .queueCapacity(queueCapacity)
                            .flushInterval(Duration.ofSeconds(flushIntervalSeconds))
                            .shutdownTimeout(Duration.ofSeconds(shutdownTimeoutSeconds));
            shipper = pipe.build();
            ownClient = client;
            return true;
        } catch (WatchTower15Exception e) {
            if (client != null) {
                client.close();
            }
            addError(
                    "WatchTower15 appender '"
                            + getName()
                            + "' did not start: "
                            + e.getMessage()
                            + " (logsToken, ingestUrl, WT15_LOGS_TOKEN and WT15_INGEST_URL are the options)");
            return false;
        }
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

    private static String describe(Throwable e) {
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    @Override
    protected void append(ILoggingEvent event) {
        try {
            LogShipper pipe = shipper;
            Encoder<ILoggingEvent> enc = encoder;
            if (pipe == null || enc == null) {
                return;
            }
            String logger = event.getLoggerName();
            if (logger != null
                    && (logger.equals(OWN_PACKAGE) || logger.startsWith(OWN_PACKAGE + "."))) {
                return;
            }
            if (SHIPPER_THREAD.equals(event.getThreadName())) {
                return;
            }
            String text = new String(enc.encode(event), StandardCharsets.UTF_8);
            int end = text.length();
            while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
                end--;
            }
            if (end == 0) {
                return;
            }
            pipe.offer(
                    LogLine.builder()
                            .message(text.substring(0, end))
                            .loggedAt(Instant.ofEpochMilli(event.getTimeStamp()))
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
        int v = level.toInt();
        if (v >= Level.ERROR_INT) {
            return "error";
        }
        if (v >= Level.WARN_INT) {
            return "warning";
        }
        if (v >= Level.INFO_INT) {
            return "info";
        }
        return "debug";
    }

    /** How many events failed inside <code>append()</code> and were swallowed. */
    long swallowed() {
        return swallowed.get();
    }

    @Override
    public void stop() {
        if (!isStarted()) {
            return;
        }
        try {
            super.stop();
        } catch (RuntimeException e) {
            // Stopping never throws.
        }
        try {
            LogShipper pipe = shipper;
            if (pipe != null && given == null) {
                pipe.close(Duration.ofSeconds(shutdownTimeoutSeconds));
            }
        } catch (RuntimeException e) {
            // Stopping never throws.
        }
        try {
            WatchTower15Client client = ownClient;
            if (client != null) {
                client.close();
            }
        } catch (RuntimeException e) {
            // Stopping never throws.
        } finally {
            ownClient = null;
        }
    }
}
