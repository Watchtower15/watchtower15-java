package com.watchtower15.ingest;

import com.watchtower15.JsonObject;
import com.watchtower15.ResponseInfo;
import com.watchtower15.internal.generated.House;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** What a push sent and what the server accepted, summed over every chunk. */
public final class IngestResult {
    /** Every reason metric ingest can reject a point for; each is present at 0 when none was. */
    public static final List<String> METRIC_REJECTION_REASONS = House.INGEST_REJECTION_REASONS;

    private final String kind;
    private final boolean accepted;
    private final long count;
    private final long sent;
    private final Map<String, Long> rejected;
    private final List<String> batchIds;
    private final List<String> idempotencyKeys;
    private final int chunks;
    private final List<JsonObject> raw;
    private final transient @Nullable ResponseInfo responseInfo;

    /** A result the SDK built from the answers of its chunks. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public IngestResult(
            String kind,
            boolean accepted,
            long count,
            long sent,
            Map<String, Long> rejected,
            List<String> batchIds,
            List<String> idempotencyKeys,
            int chunks,
            List<JsonObject> raw,
            @Nullable ResponseInfo responseInfo) {
        this.kind = kind;
        this.accepted = accepted;
        this.count = count;
        this.sent = sent;
        this.rejected = Collections.unmodifiableMap(new LinkedHashMap<>(rejected));
        this.batchIds = List.copyOf(batchIds);
        this.idempotencyKeys = List.copyOf(idempotencyKeys);
        this.chunks = chunks;
        this.raw = List.copyOf(raw);
        this.responseInfo = responseInfo;
    }

    /** The result of a push of nothing: nothing was sent, every reason at 0. */
    public static IngestResult empty(String kind) {
        return new IngestResult(
                kind,
                false,
                0,
                0,
                zeroRejected(kind),
                new ArrayList<>(),
                new ArrayList<>(),
                0,
                new ArrayList<>(),
                null);
    }

    /** The rejection counts at zero: every reason for metrics, none for logs. */
    public static Map<String, Long> zeroRejected(String kind) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (kind.equals("metrics")) {
            for (String reason : METRIC_REJECTION_REASONS) {
                out.put(reason, 0L);
            }
        }
        return out;
    }

    /** <code>metrics</code> or <code>logs</code>. */
    public String kind() {
        return kind;
    }

    /** Whether any chunk was accepted. */
    public boolean accepted() {
        return accepted;
    }

    /** The points or lines the server read, summed over the chunks. */
    public long count() {
        return count;
    }

    /** The points or lines the SDK sent. */
    public long sent() {
        return sent;
    }

    /** How many points each reason refused; every reason is present for metrics. */
    public Map<String, Long> rejected() {
        return rejected;
    }

    /** The batch ids of the chunks that queued one. */
    public List<String> batchIds() {
        return batchIds;
    }

    /** The key each chunk was sent under. */
    public List<String> idempotencyKeys() {
        return idempotencyKeys;
    }

    /** The chunks sent. */
    public int chunks() {
        return chunks;
    }

    /** Each chunk's <code>data</code>. */
    public List<JsonObject> raw() {
        return raw;
    }

    /** The last chunk's answer: its status, request id and rate limit. */
    public Optional<ResponseInfo> responseInfo() {
        return Optional.ofNullable(responseInfo);
    }

    /** The points refused for any reason. */
    public long rejectedTotal() {
        long total = 0;
        for (long n : rejected.values()) {
            total += n;
        }
        return total;
    }

    @Override
    public String toString() {
        return "IngestResult{kind="
                + kind
                + ", accepted="
                + accepted
                + ", count="
                + count
                + ", sent="
                + sent
                + ", chunks="
                + chunks
                + ", rejectedTotal="
                + rejectedTotal()
                + "}";
    }
}
