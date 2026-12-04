package com.watchtower15.ingest;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.RequestOptions;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.errors.InvalidPayloadException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.internal.ChunkPusher;
import com.watchtower15.internal.ErrorMapper;
import com.watchtower15.internal.Sender;
import com.watchtower15.internal.generated.House;
import com.watchtower15.internal.json.JacksonWriter;
import com.watchtower15.internal.json.Json;
import java.io.IOException;
import java.io.StringWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Pushes custom metric points and lists the source's metrics. */
public final class MetricsPublisher {
    /** A point older than this many days is in the backfill tier, where it needs a content key. */
    public static final int BACKFILL_AGE_DAYS = (int) House.CAPS_BACKFILL_AGE_DAYS;

    private static final String PATH = "/api/metric-sources/ingest";

    private final Sender sender;

    /** The publisher of a client; the client makes it. */
    public MetricsPublisher(Sender sender) {
        this.sender = sender;
    }

    /** The hex SHA-256 of the metric token: what the aggregator's keys are made from. */
    public String tokenHash() {
        return sender.tokenHash(Sender.Credential.METRICS);
    }

    /** The clock of the client the publisher belongs to. */
    public com.watchtower15.SdkClock clock() {
        return sender.clock();
    }

    /** Pushes the points, in chunks of at most 1,000 points and 1,000,000 bytes. */
    public IngestResult push(List<MetricPoint> points) {
        return push(points, null, null);
    }

    /** Pushes the points under the caller's key: 1 to 100 printable ASCII characters, no space. */
    public IngestResult push(List<MetricPoint> points, @Nullable String idempotencyKey) {
        return push(points, idempotencyKey, null);
    }

    /** Pushes the points with the call's options. */
    public IngestResult push(List<MetricPoint> points, @Nullable RequestOptions options) {
        return push(points, null, options);
    }

    /** Pushes the points under the caller's key and with the call's options. */
    public IngestResult push(
            List<MetricPoint> points,
            @Nullable String idempotencyKey,
            @Nullable RequestOptions options) {
        if (points.isEmpty()) {
            return IngestResult.empty("metrics");
        }
        sender.tokenHash(Sender.Credential.METRICS);
        Instant cutoff = sender.now().minus(Duration.ofDays(BACKFILL_AGE_DAYS));
        List<String> encoded = new ArrayList<>();
        List<Boolean> backfill = new ArrayList<>();
        for (int index = 0; index < points.size(); index++) {
            MetricPoint point = points.get(index);
            boolean hasMetric = point.metric() != null && !point.metric().isEmpty();
            boolean hasUuid = point.metricUuid() != null && !point.metricUuid().isEmpty();
            if (!hasMetric && !hasUuid) {
                throw new InvalidPayloadException(
                        "point " + index + " needs a metric (its key) or a metricUuid");
            }
            if (point.metricType() == null && !hasUuid) {
                throw new InvalidPayloadException(
                        "point " + index + " needs a metricType (count or level)");
            }
            if (point.metricType() != null
                    && point.metricType().known() == MetricType.Known._UNKNOWN) {
                throw new InvalidPayloadException(
                        "point " + index + " has a metricType that is not count or level");
            }
            if (!Double.isFinite(point.value())) {
                throw new InvalidPayloadException(
                        "point " + index + " has a value that is not a finite number");
            }
            Instant at = point.recordedAt();
            backfill.add(at != null && at.isBefore(cutoff));
            encoded.add(encode(point));
        }
        return ChunkPusher.push(
                sender,
                new ChunkPusher.Target(
                        "metrics",
                        "points",
                        "metricSources.ingest",
                        sender.ingestUrl() + PATH,
                        Sender.Credential.METRICS,
                        (int) House.CAPS_METRICS_MAX_ITEMS,
                        (int) House.CAPS_METRICS_MAX_BYTES),
                encoded,
                backfill,
                idempotencyKey,
                options);
    }

    private static String encode(MetricPoint point) {
        StringWriter text = new StringWriter();
        try (JacksonWriter out = new JacksonWriter(Json.generator(text))) {
            out.beginObject();
            if (point.metric() != null) {
                out.name("metric");
                out.stringValue(point.metric());
            }
            if (point.metricUuid() != null) {
                out.name("metric_uuid");
                out.stringValue(point.metricUuid());
            }
            out.name("value");
            if (point.isIntegral()) {
                out.longValue((long) point.value());
            } else {
                out.doubleValue(point.value());
            }
            if (point.metricType() != null) {
                out.name("metric_type");
                out.stringValue(point.metricType().value());
            }
            if (point.recordedAt() != null) {
                out.name("recorded_at");
                out.longValue(point.recordedAt().toEpochMilli());
            }
            out.endObject();
        } catch (IOException e) {
            throw new InvalidPayloadException("a point cannot be encoded as JSON");
        }
        return text.toString();
    }

    /** The source's metrics, their status and the organisation's allowance: a read-only call. */
    public MetricSourceListing list() {
        return list(null);
    }

    /** As list(), with the call's options. */
    public MetricSourceListing list(@Nullable RequestOptions options) {
        Sender.Answer answer =
                sender.execute(
                        new Sender.Request(
                                ErrorMapper.INGEST,
                                Sender.Credential.METRICS,
                                "metricSources.metricsList",
                                "GET",
                                sender.ingestUrl() + PATH,
                                Sender.Policy.READ,
                                null,
                                Map.of(),
                                false),
                        options);
        JsonObject data = ChunkPusher.data(answer);
        List<SourceMetric> metrics = new ArrayList<>();
        if (data.has("metrics") && data.get("metrics").isArray()) {
            for (JsonValue item : data.get("metrics").asArray().items()) {
                if (item.isObject()) {
                    JsonObject o = item.asObject();
                    metrics.add(
                            new SourceMetric(
                                    text(o, "uuid"),
                                    text(o, "key"),
                                    text(o, "type"),
                                    text(o, "status")));
                }
            }
        } else {
            throw new UnexpectedResponseException(
                    "WatchTower15 API: the listing has no metrics array");
        }
        long max = 0;
        long used = 0;
        if (data.has("limits") && data.get("limits").isObject()) {
            JsonObject limits = data.get("limits").asObject();
            max = number(limits, "max_metrics");
            used = number(limits, "used");
        }
        return new MetricSourceListing(metrics, max, used);
    }

    private static String text(JsonObject o, String name) {
        return o.has(name) && o.get(name).isString() ? o.get(name).asString() : "";
    }

    private static long number(JsonObject o, String name) {
        return o.has(name) && o.get(name).isNumber() ? o.get(name).asLong() : 0;
    }
}
