package com.watchtower15.internal.pipe;

import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.AuthenticationException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.PermissionException;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.internal.Sender;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The aggregator's frozen-bucket pipe, shared with the Micrometer registry: how a bucket's points
 * become chunks with fixed keys (D21), and how a failed push is read (PHP's status table).
 */
public final class Pipe {
    private static final int CHUNK = 1_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Pipe() {}

    /** One frozen chunk: its points, its key, and whether it has been sent or dropped. */
    public static final class Chunk {
        private final List<MetricPoint> points;
        private final String key;
        private boolean done;
        private boolean dropped;

        Chunk(List<MetricPoint> points, String key) {
            this.points = points;
            this.key = key;
        }

        /** The points, in the order they were frozen and will always be sent. */
        public List<MetricPoint> points() {
            return points;
        }

        /** The idempotency key the chunk is sent under, now and on every resend. */
        public String key() {
            return key;
        }

        /** Whether the chunk was accepted, or refused for good. */
        public boolean isDone() {
            return done;
        }

        /** Marks the chunk accepted. */
        public void markDone() {
            done = true;
        }

        /** Marks the chunk refused for good: it is never sent again. */
        public void markDropped() {
            done = true;
            dropped = true;
        }

        /** Opens an accepted chunk again, so a resend of the bucket carries it too. */
        public void reopen() {
            if (!dropped) {
                done = false;
            }
        }
    }

    /**
     * Freezes a bucket's points as chunks of at most 1,000, under a nonce of their own: the points
     * sorted by key, each chunk's key made from the token hash, the nonce, the bucket and the
     * chunk's own bytes.
     */
    public static List<Chunk> freeze(long minute, String tokenHash, List<MetricPoint> unsorted) {
        List<MetricPoint> points = new ArrayList<>(unsorted);
        points.sort(Comparator.comparing(p -> String.valueOf(p.metric())));
        List<Chunk> out = new ArrayList<>();
        if (points.isEmpty()) {
            return out;
        }
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        String nonceHash = Sender.sha256(nonce);
        for (int from = 0, index = 0; from < points.size(); from += CHUNK, index++) {
            List<MetricPoint> part =
                    List.copyOf(points.subList(from, Math.min(points.size(), from + CHUNK)));
            StringBuilder canonical = new StringBuilder();
            for (MetricPoint p : part) {
                canonical
                        .append(p.metric())
                        .append(':')
                        .append(p.metricType() == null ? "" : p.metricType().value())
                        .append(':')
                        .append(
                                p.isIntegral()
                                        ? Long.toString((long) p.value())
                                        : Double.toString(p.value()))
                        .append('\n');
            }
            String chunkHash = Sender.sha256(canonical.toString().getBytes(StandardCharsets.UTF_8));
            String material =
                    tokenHash + "|" + nonceHash + "|60|" + minute + "|" + index + "|" + chunkHash;
            out.add(
                    new Chunk(
                            part,
                            "wt15agg-" + Sender.sha256(material.getBytes(StandardCharsets.UTF_8))));
        }
        return out;
    }

    /** What a failed push means. */
    public enum Failure {
        /** A 401 or 403: the chunk is kept and the run stops. */
        AUTH("auth", true, false),
        /** No usable configuration: kept, the run stops. */
        CONFIG("config", true, false),
        /** A 3xx: kept, the run stops. */
        REDIRECT("redirect", true, false),
        /** No answer: kept, the run stops. */
        TRANSPORT("transport", true, false),
        /** A 4xx no resend would change: dropped, the run goes on. */
        DROPPED_REJECTED("dropped_rejected", false, true),
        /** Anything else, a 5xx or a 429 included: kept, the run stops. */
        INTERNAL("internal", true, false);

        private final String counter;
        private final boolean stops;
        private final boolean drops;

        Failure(String counter, boolean stops, boolean drops) {
            this.counter = counter;
            this.stops = stops;
            this.drops = drops;
        }

        /** The error counter and stop reason. */
        public String counter() {
            return counter;
        }

        /** Whether the run stops after this failure. */
        public boolean stops() {
            return stops;
        }

        /** Whether the chunk is dropped for good. */
        public boolean drops() {
            return drops;
        }
    }

    /** Reads a failed push by PHP's status table. */
    public static Failure classify(RuntimeException e) {
        if (e instanceof AuthenticationException || e instanceof PermissionException) {
            return Failure.AUTH;
        }
        if (e instanceof ConfigurationException) {
            return Failure.CONFIG;
        }
        if (e instanceof ApiConnectionException) {
            return Failure.TRANSPORT;
        }
        if (e instanceof ApiException api) {
            int status = api.statusCode().orElse(-1);
            if (status >= 300 && status < 400) {
                return Failure.REDIRECT;
            }
            if (status >= 400 && status < 500 && status != 408 && status != 429) {
                return Failure.DROPPED_REJECTED;
            }
        }
        return Failure.INTERNAL;
    }
}
