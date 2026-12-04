package com.watchtower15.ingest;

import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** One log line. <code>push</code> refuses a blank message and names the line's index. */
public final class LogLine {
    private final String message;
    private final @Nullable Instant loggedAt;
    private final @Nullable String logLevel;
    private final @Nullable String streamName;
    private final @Nullable String rawLine;

    private LogLine(Builder b) {
        this.message = Objects.requireNonNullElse(b.message, "");
        this.loggedAt = b.loggedAt;
        this.logLevel = b.logLevel;
        this.streamName = b.streamName;
        this.rawLine = b.rawLine;
    }

    /** A new builder. */
    public static Builder builder() {
        return new Builder();
    }

    /** A line with a message and nothing else. */
    public static LogLine of(String message) {
        return builder().message(message).build();
    }

    /** The message. */
    public String message() {
        return message;
    }

    /** When the line was logged; the time it is received when null. */
    public @Nullable Instant loggedAt() {
        return loggedAt;
    }

    /** The level: debug, info, notice, warning, error, critical, alert or emergency. */
    public @Nullable String logLevel() {
        return logLevel;
    }

    /** The stream the line belongs to. */
    public @Nullable String streamName() {
        return streamName;
    }

    /** The original unparsed line. */
    public @Nullable String rawLine() {
        return rawLine;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof LogLine o
                && message.equals(o.message)
                && Objects.equals(loggedAt, o.loggedAt)
                && Objects.equals(logLevel, o.logLevel)
                && Objects.equals(streamName, o.streamName)
                && Objects.equals(rawLine, o.rawLine);
    }

    @Override
    public int hashCode() {
        return Objects.hash(message, loggedAt, logLevel, streamName, rawLine);
    }

    @Override
    public String toString() {
        return "LogLine{logLevel="
                + logLevel
                + ", streamName="
                + streamName
                + ", loggedAt="
                + loggedAt
                + "}";
    }

    /** Builds a LogLine. */
    public static final class Builder {
        private @Nullable String message;
        private @Nullable Instant loggedAt;
        private @Nullable String logLevel;
        private @Nullable String streamName;
        private @Nullable String rawLine;

        private Builder() {}

        /** The message; cut at 65,536 UTF-8 bytes on a character boundary. */
        public Builder message(String message) {
            this.message = message;
            return this;
        }

        /** When the line was logged. */
        public Builder loggedAt(@Nullable Instant loggedAt) {
            this.loggedAt = loggedAt;
            return this;
        }

        /** The level. */
        public Builder logLevel(@Nullable String logLevel) {
            this.logLevel = logLevel;
            return this;
        }

        /** The stream: a stable, low-cardinality label. */
        public Builder streamName(@Nullable String streamName) {
            this.streamName = streamName;
            return this;
        }

        /** The original unparsed line; cut as the message is. */
        public Builder rawLine(@Nullable String rawLine) {
            this.rawLine = rawLine;
            return this;
        }

        /** Builds the line. */
        public LogLine build() {
            return new LogLine(this);
        }
    }
}
