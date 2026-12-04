package com.watchtower15.internal.logs;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * What the log pipes of one process know about a token: the volume stop, the hold after a failure
 * and when each kind of report was last made. Kept per token hash, in memory.
 */
public final class LogState {
    private static final ConcurrentHashMap<String, LogState> STATES = new ConcurrentHashMap<>();

    private @Nullable Instant stopUntil;
    private @Nullable Instant holdUntil;
    private final Map<String, Instant> reported = new HashMap<>();
    private final Map<String, Long> suppressed = new HashMap<>();

    private LogState() {}

    /** The state of a token hash. */
    public static LogState of(String tokenHash) {
        return STATES.computeIfAbsent(tokenHash, h -> new LogState());
    }

    /** Forgets every state: for a test. */
    public static void reset() {
        STATES.clear();
    }

    /**
     * <code>volume_limit</code> or <code>held</code> while one is open at the instant, else null.
     */
    public synchronized @Nullable String blocked(Instant now) {
        if (stopUntil != null && now.isBefore(stopUntil)) {
            return "volume_limit";
        }
        if (holdUntil != null && now.isBefore(holdUntil)) {
            return "held";
        }
        return null;
    }

    /** Stops the volume until the instant. */
    public synchronized void stopUntil(Instant until) {
        stopUntil = until;
    }

    /** Holds the sending for the duration from now. */
    public synchronized void hold(Instant now, Duration duration) {
        holdUntil = now.plus(duration);
    }

    /**
     * Whether a report of this kind is due: the first, or one after the interval. Reports inside
     * the interval are counted; the count comes back with the next due report through {@link
     * #takeSuppressed}.
     */
    public synchronized boolean reportDue(String kind, Instant now, Duration interval) {
        Instant last = reported.get(kind);
        if (last == null || !now.isBefore(last.plus(interval))) {
            reported.put(kind, now);
            return true;
        }
        suppressed.merge(kind, 1L, Long::sum);
        return false;
    }

    /** How many reports of the kind were held back since the last one made. */
    public synchronized long takeSuppressed(String kind) {
        Long n = suppressed.remove(kind);
        return n == null ? 0 : n;
    }
}
