package com.watchtower15.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.InvalidPayloadException;
import com.watchtower15.errors.ServerException;
import com.watchtower15.testing.FakeClient;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** N1 to N9 and F2: the publishers, their chunks and keys, and the fake's push. */
class IngestTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock(Instant.parse("2026-12-04T12:00:00Z"));

    private WatchTower15Client client() {
        return WatchTower15Client.builder()
                .metricsToken("wt15ms_" + HEX)
                .logsToken("wt15ls_" + HEX)
                .transport(transport)
                .clock(clock)
                .build();
    }

    private static String accepted(String field, int n) {
        String rejected =
                field.equals("points") ? ",\"rejected\":{\"too_old\":2,\"bad_metric_key\":1}" : "";
        return "{\"accepted\":true,\"batch_id\":\"b"
                + n
                + "\",\""
                + field
                + "\":"
                + n
                + rejected
                + "}";
    }

    private void enqueueAccepted(String field, int chunks) {
        for (int i = 0; i < chunks; i++) {
            transport.enqueue(
                    MockTransport.json(
                            200,
                            "{\"status\":\"success\",\"status_code\":200,\"data\":"
                                    + accepted(field, i + 1)
                                    + ",\"request_id\":\"r\",\"timestamp\":0}"));
        }
    }

    private static List<MetricPoint> points(int n) {
        List<MetricPoint> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(MetricPoint.count("orders.placed", i));
        }
        return out;
    }

    private static JsonObject body(MockTransport.Recorded request) {
        return JsonValue.parse(request.body()).asObject();
    }

    @Test
    void n1TwoThousandFiveHundredPointsGoInThreeChunksInOrder() {
        enqueueAccepted("points", 3);
        IngestResult result = client().ingest().metrics().push(points(2500));
        assertEquals(3, result.chunks());
        assertEquals(2500, result.sent());
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(3, sent.size());
        long next = 0;
        for (MockTransport.Recorded r : sent) {
            List<JsonValue> items = body(r).get("points").asArray().items();
            assertTrue(items.size() <= 1000);
            assertTrue(r.body().length() <= 1_000_000);
            for (JsonValue p : items) {
                assertEquals(next++, p.asObject().get("value").asLong());
            }
        }
        assertEquals(2500, next);
        assertEquals(1000, body(sent.get(0)).get("points").asArray().items().size());
        assertEquals(500, body(sent.get(2)).get("points").asArray().items().size());
        assertEquals("application/json", sent.get(0).headers().get("Content-Type").get(0));
        assertFalse(sent.get(0).headers().containsKey("Content-Encoding"));
        assertEquals(1 + 1 + 1, result.batchIds().size());
        assertEquals(6, result.rejected().get("too_old") + 0);
        assertEquals(9, result.rejectedTotal());
        assertTrue(result.accepted());
        assertEquals("r", result.responseInfo().orElseThrow().requestId().orElse("r"));
    }

    private static MetricPoint old(Instant now) {
        return MetricPoint.builder()
                .metric("old.metric")
                .value(1)
                .metricType(com.watchtower15.api.models.MetricType.COUNT)
                .recordedAt(now.minus(Duration.ofDays(31)))
                .build();
    }

    @Test
    void n2AnOldPointSentTwiceHasTheSameContentKey() {
        enqueueAccepted("points", 2);
        WatchTower15Client client = client();
        IngestResult a = client.ingest().metrics().push(List.of(old(clock.now())));
        IngestResult b = client.ingest().metrics().push(List.of(old(clock.now())));
        assertEquals(a.idempotencyKeys(), b.idempotencyKeys());
        assertTrue(a.idempotencyKeys().get(0).startsWith("wt15java-"));
        assertEquals(
                transport.requests().get(0).headers().get("Idempotency-Key"),
                transport.requests().get(1).headers().get("Idempotency-Key"));
    }

    @Test
    void n3RecentPointsSentTwiceHaveDifferentKeys() {
        enqueueAccepted("points", 2);
        WatchTower15Client client = client();
        IngestResult a = client.ingest().metrics().push(points(2));
        IngestResult b = client.ingest().metrics().push(points(2));
        assertFalse(a.idempotencyKeys().equals(b.idempotencyKeys()));
    }

    @Test
    void n4ACallerKeyIsSuffixedPerChunkAndRefusedWhenMalformed() {
        enqueueAccepted("points", 3);
        IngestResult result = client().ingest().metrics().push(points(2100), "my-key");
        assertEquals(List.of("my-key/0", "my-key/1", "my-key/2"), result.idempotencyKeys());
        assertEquals(
                List.of("my-key/1"), transport.requests().get(1).headers().get("Idempotency-Key"));
        int before = transport.requests().size();
        InvalidPayloadException tooLong =
                assertThrows(
                        InvalidPayloadException.class,
                        () -> client().ingest().metrics().push(points(1), "k".repeat(101)));
        assertTrue(tooLong.getMessage().contains("idempotency key"));
        assertThrows(
                InvalidPayloadException.class,
                () -> client().ingest().metrics().push(points(1), "has space"));
        assertThrows(
                InvalidPayloadException.class,
                () -> client().ingest().logs().push(List.of(LogLine.of("x")), "has space"));
        assertEquals(before, transport.requests().size());
    }

    @Test
    void n4ARetryKeepsTheSameKeyAndBody() {
        transport.enqueue(MockTransport.json(503, "{}"));
        enqueueAccepted("points", 1);
        client().ingest().metrics().push(points(1), "retry-key");
        assertEquals(2, transport.requests().size());
        assertEquals(
                transport.requests().get(0).headers().get("Idempotency-Key"),
                transport.requests().get(1).headers().get("Idempotency-Key"));
        assertEquals(transport.requests().get(0).body(), transport.requests().get(1).body());
    }

    @Test
    void n5ANonFiniteValueOrAMissingTypeIsRefusedNamingTheIndex() {
        List<MetricPoint> nan = new ArrayList<>(points(2));
        nan.add(MetricPoint.count("x", Double.NaN));
        InvalidPayloadException e =
                assertThrows(
                        InvalidPayloadException.class, () -> client().ingest().metrics().push(nan));
        assertTrue(e.getMessage().contains("point 2"), e.getMessage());
        List<MetricPoint> untyped = new ArrayList<>(points(1));
        untyped.add(MetricPoint.builder().metric("x").value(1).build());
        InvalidPayloadException t =
                assertThrows(
                        InvalidPayloadException.class,
                        () -> client().ingest().metrics().push(untyped));
        assertTrue(t.getMessage().contains("point 1"), t.getMessage());
        assertTrue(transport.requests().isEmpty());
    }

    @Test
    void n6AnOversizedMessageIsCutOnACharacterBoundary() {
        enqueueAccepted("lines", 1);
        String long70k = "a".repeat(65_535) + "😀" + "b".repeat(5000);
        client().ingest().logs().push(List.of(LogLine.of(long70k)));
        String message =
                body(transport.requests().get(0))
                        .get("lines")
                        .asArray()
                        .items()
                        .get(0)
                        .asObject()
                        .get("message")
                        .asString();
        assertEquals(65_535, message.getBytes(StandardCharsets.UTF_8).length);
        assertEquals("a".repeat(65_535), message);
    }

    @Test
    void n7AFailedSecondChunkKeepsTheFirstAsTheInexactPartialResult() {
        enqueueAccepted("points", 1);
        transport.enqueue(
                MockTransport.problem(
                        500, "{\"status\":500,\"code\":\"server_error\",\"detail\":\"boom\"}"));
        ApiException e =
                assertThrows(
                        ServerException.class,
                        () -> client().ingest().metrics().push(points(2500), null, retries0()));
        IngestResult partial = (IngestResult) e.partialResult().orElseThrow();
        assertEquals(1, partial.chunks());
        assertEquals(1000, partial.sent());
        assertEquals(2, transport.requests().size());
        assertEquals(500, e.statusCode().getAsInt());
        assertTrue(e.responseInfo().isPresent());
        assertEquals(500, e.responseInfo().orElseThrow().statusCode());
        assertEquals(200, partial.responseInfo().orElseThrow().statusCode());
    }

    private static com.watchtower15.RequestOptions retries0() {
        return com.watchtower15.RequestOptions.builder().maxRetries(0).build();
    }

    @Test
    void n8AnEmptyPushSendsNothingAndEveryReasonIsAtZero() {
        IngestResult metrics = client().ingest().metrics().push(List.of());
        assertEquals(0, metrics.chunks());
        assertEquals(IngestResult.METRIC_REJECTION_REASONS.size(), metrics.rejected().size());
        assertEquals(0, metrics.rejectedTotal());
        assertFalse(metrics.accepted());
        IngestResult logs = client().ingest().logs().push(List.of());
        assertTrue(logs.rejected().isEmpty());
        assertTrue(transport.requests().isEmpty());
    }

    @Test
    void n9TheRejectionReasonsAndTheOperationsMatchTheIngestSpec() throws Exception {
        String dir = System.getenv("WT15_SDK_SPEC_DIR");
        Path spec =
                (dir != null ? Path.of(dir) : Path.of("..", "..", "spec")).resolve("ingest.json");
        if (!Files.exists(spec)) {
            if ("1".equals(System.getenv("WT15_SDK_TEST_REQUIRE_SPEC"))) {
                throw new AssertionError("the spec is required here and " + spec + " is missing");
            }
            Assumptions.abort("the spec folder is not here: " + spec);
        }
        JsonObject doc = JsonValue.parse(Files.readString(spec)).asObject();
        JsonObject rejected =
                doc.get("components")
                        .asObject()
                        .get("schemas")
                        .asObject()
                        .get("MetricSourcesIngestResource")
                        .asObject()
                        .get("properties")
                        .asObject()
                        .get("rejected")
                        .asObject()
                        .get("properties")
                        .asObject();
        assertEquals(new HashSet<>(IngestResult.METRIC_REJECTION_REASONS), rejected.names());
        Set<String> ids = new HashSet<>();
        for (Map.Entry<String, JsonValue> path : doc.get("paths").asObject().members().entrySet()) {
            for (Map.Entry<String, JsonValue> op :
                    path.getValue().asObject().members().entrySet()) {
                if (op.getValue().isObject() && op.getValue().asObject().has("operationId")) {
                    ids.add(op.getValue().asObject().get("operationId").asString());
                }
            }
        }
        assertEquals(
                Set.of("metricSources.ingest", "metricSources.metricsList", "logSources.ingest"),
                ids,
                "a new ingest operation needs a publisher and a place here");
    }

    @Test
    void listReadsTheSourcesMetricsAndTheAllowance() {
        transport.enqueue(
                MockTransport.json(
                        200,
                        "{\"status\":\"success\",\"status_code\":200,\"data\":{\"metrics\":[{\"uuid\":\"u1\",\"key\":\"a\",\"type\":\"count\",\"status\":\"active\"}],\"limits\":{\"max_metrics\":100,\"used\":7}},\"request_id\":\"r\",\"timestamp\":0}"));
        MetricSourceListing listing = client().ingest().metrics().list();
        assertEquals(1, listing.metrics().size());
        assertEquals("a", listing.metrics().get(0).key());
        assertEquals(100, listing.maxMetrics());
        assertEquals(7, listing.used());
        assertEquals("GET", transport.requests().get(0).method());
        assertTrue(transport.requests().get(0).url().endsWith("/api/metric-sources/ingest"));
    }

    @Test
    void f2TheFakePushIsAnsweredAcceptedAndRecorded() {
        FakeClient fake = new FakeClient();
        IngestResult metrics =
                fake.ingest()
                        .metrics()
                        .push(List.of(MetricPoint.count("a", 1), MetricPoint.level("b", 2.5)));
        assertTrue(metrics.accepted());
        assertEquals(2, metrics.count());
        assertEquals(0, metrics.rejectedTotal());
        assertEquals(2, fake.pushedPoints().size());
        assertEquals("a", fake.pushedPoints().get(0).get("metric").asString());
        IngestResult logs = fake.ingest().logs().push(List.of(LogLine.of("hello")));
        assertEquals(1, logs.count());
        assertEquals("hello", fake.pushedLines().get(0).get("message").asString());
        fake.assertPushed();
        fake.assertCalled("metricSources.ingest", 1);
        fake.assertCalled("logSources.ingest", 1);
        assertThrows(AssertionError.class, () -> new FakeClient().assertPushed());
    }
}
