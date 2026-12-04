package com.watchtower15.logs;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** What one flush of the pipe did: counts and reasons only, never a line or a token. */
public final class LogFlushReport {
    private final long linesSent;
    private final Map<String, Long> notSent;
    private final int requests;
    private final @Nullable String failure;

    /** A report the shipper built. */
    public LogFlushReport(
            long linesSent, Map<String, Long> notSent, int requests, @Nullable String failure) {
        this.linesSent = linesSent;
        this.notSent = Collections.unmodifiableMap(new LinkedHashMap<>(notSent));
        this.requests = requests;
        this.failure = failure;
    }

    /** The lines the server was sent. */
    public long linesSent() {
        return linesSent;
    }

    /** Lines that were not sent, by reason; only the reasons that happened. */
    public Map<String, Long> notSent() {
        return notSent;
    }

    /** The requests made. */
    public int requests() {
        return requests;
    }

    /** The failure that ended the send, as a short reason, when one did. */
    public Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public String toString() {
        return "LogFlushReport{linesSent="
                + linesSent
                + ", notSent="
                + notSent
                + ", requests="
                + requests
                + ", failure="
                + failure
                + "}";
    }
}
