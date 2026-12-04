package com.watchtower15.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.SdkClock;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.internal.ShutdownHooks;
import com.watchtower15.testing.FakeAggregator;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** A5 to A10, A15, A16, F3, the status table and the heartbeat. */
class AggregatorStatusTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final Duration FIVE = Duration.ofSeconds(5);

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock(Instant.parse("2026-12-04T12:00:00Z"));

    private WatchTower15Client client() {
        return WatchTower15Client.builder()
                .metricsToken("wt15ms_" + HEX)
                .transport(transport)
                .clock(clock)
                .build();
    }

    private Aggregator manual() {
        return Aggregator.builder(client()).manualFlush(true).build();
    }

    private void accept(int times) {
        for (int i = 0; i < times; i++) {
            transport.enqueue(
                    MockTransport.json(
                            200,
                            "{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                    + "\"batch_id\":\"b\",\"points\":1},\"request_id\":\"r\","
                                    + "\"timestamp\":0}"));
        }
    }

    private static List<JsonValue> points(MockTransport.Recorded request) {
        return JsonValue.parse(request.body()).asObject().get("points").asArray().items();
    }

    @Test
    void a5A401KeepsTheChunkAndForgetsTheSuppliedToken() {
        AtomicInteger asked = new AtomicInteger();
        WatchTower15Client supplied =
                WatchTower15Client.builder()
                        .metricsToken(() -> {
                            asked.incrementAndGet();
                            return "wt15ms_" + HEX;
                        })
                        .transport(transport)
                        .clock(clock)
                        .build();
        Aggregator aggregator = Aggregator.builder(supplied).manualFlush(true).build();
        aggregator.increment("orders");
        transport.enqueue(MockTransport.problem(401, "{\"title\":\"no\"}"));
        FlushReport first = aggregator.flush(FIVE);
        assertEquals("auth", first.stopReason().orElseThrow());
        assertEquals(1L, first.errors().get("auth"));
        assertEquals(1, asked.get());
        accept(1);
        FlushReport second = aggregator.flush(FIVE);
        assertEquals(1, second.bucketsSent());
        assertEquals(2, asked.get());
    }

    @Test
    void aSuppliedTokenIsKeptThreeHundredSecondsThenAskedAgain() {
        AtomicInteger asked = new AtomicInteger();
        WatchTower15Client supplied =
                WatchTower15Client.builder()
                        .metricsToken(() -> {
                            asked.incrementAndGet();
                            return "wt15ms_" + HEX;
                        })
                        .transport(transport)
                        .clock(clock)
                        .build();
        assertEquals(0, asked.get());
        accept(3);
        supplied.ingest().metrics().tokenHash();
        supplied.ingest().metrics().tokenHash();
        assertEquals(1, asked.get());
        clock.advance(Duration.ofSeconds(299));
        supplied.ingest().metrics().tokenHash();
        assertEquals(1, asked.get());
        clock.advance(Duration.ofSeconds(2));
        supplied.ingest().metrics().tokenHash();
        assertEquals(2, asked.get());
    }

    @Test
    void a6A422IsDroppedAndTheRunGoesOn() {
        Aggregator aggregator = manual();
        aggregator.increment("a");
        clock.advance(Duration.ofSeconds(60));
        aggregator.increment("b");
        clock.advance(Duration.ofSeconds(70));
        transport.enqueue(MockTransport.problem(422, "{\"title\":\"bad\"}"));
        accept(1);
        FlushReport report = aggregator.flushClosed();
        assertEquals(2, report.requests());
        assertEquals(1, report.chunksDropped());
        assertEquals(2, report.bucketsSent());
        assertEquals(1L, report.errors().get("dropped_rejected"));
        assertTrue(report.stopReason().isEmpty());
    }

    @Test
    void a7SixtyOneMinutesOfAStoppedPipeDropTheOldest() {
        Aggregator aggregator = manual();
        aggregator.increment("a");
        clock.advance(Duration.ofSeconds(130));
        transport.enqueue(MockTransport.problem(503, "{\"title\":\"down\"}"));
        aggregator.flushClosed();
        clock.advance(Duration.ofMinutes(61));
        FlushReport report = aggregator.flushClosed();
        assertEquals(1, report.bucketsDropped());
        assertEquals(1L, report.errors().get("dropped_age"));
        assertEquals(0, report.requests());
    }

    @Test
    void a8AnUndeclaredKeyAndAnInvalidKeyAreCountedNeverThrown() {
        Map<String, MetricType> allowed = new LinkedHashMap<>();
        allowed.put("known", MetricType.COUNT);
        Aggregator aggregator =
                Aggregator.builder(client()).allowList(allowed).manualFlush(true).build();
        aggregator.increment("unknown");
        aggregator.gauge("known", 1.0);
        aggregator.increment("known", -1);
        aggregator.increment("bad key!");
        aggregator.gauge("known", Double.NaN);
        aggregator.increment("known");
        FlushReport report = aggregator.flushClosed();
        assertEquals(1L, report.errors().get("not_allowed"));
        assertEquals(1L, report.errors().get("type_conflict"));
        assertEquals(1L, report.errors().get("negative_count"));
        assertEquals(1L, report.errors().get("invalid_key"));
        assertEquals(1L, report.errors().get("invalid_value"));
    }

    @Test
    void a9ADisabledAggregatorDoesNothing() {
        Aggregator aggregator = Aggregator.builder(client()).enabled(false).build();
        assertFalse(aggregator.isEnabled());
        aggregator.increment("a");
        aggregator.gauge("g", 1);
        assertEquals("disabled", aggregator.flush(FIVE).status());
        assertEquals("disabled", aggregator.close(FIVE).status());
        assertTrue(transport.requests().isEmpty());
        assertFalse(
                Thread.getAllStackTraces().keySet().stream()
                        .anyMatch(t -> t.getName().equals("watchtower15-metrics-flusher")));
    }

    @Test
    void a10CloseReturnsWithinItsTimeoutOnAHangingTransport() {
        AtomicInteger calls = new AtomicInteger();
        HttpTransport hanging =
                new HttpTransport() {
                    @Override
                    public TransportResponse execute(
                            TransportRequest request, TransportOptions options) {
                        calls.incrementAndGet();
                        try {
                            Thread.sleep(options.timeout().toMillis());
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        throw new ApiConnectionException("timed out", null, true, true, false);
                    }

                    @Override
                    public CompletableFuture<TransportResponse> executeAsync(
                            TransportRequest request, TransportOptions options) {
                        return CompletableFuture.failedFuture(new IllegalStateException());
                    }
                };
        WatchTower15Client slow =
                WatchTower15Client.builder()
                        .metricsToken("wt15ms_" + HEX)
                        .transport(hanging)
                        .clock(SdkClock.system())
                        .build();
        Aggregator aggregator = Aggregator.builder(slow).manualFlush(true).build();
        aggregator.increment("a");
        long start = System.nanoTime();
        FlushReport report = aggregator.close(Duration.ofSeconds(2));
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertTrue(ms < 2600, "took " + ms + " ms");
        assertEquals(1, calls.get());
        assertEquals("transport", report.stopReason().orElseThrow());
    }

    @Test
    void a15ASecondCloseSendsNothingAndAConfigProblemNamesTheBadEntry() {
        Map<String, MetricType> allowed = new LinkedHashMap<>();
        allowed.put("good.key", MetricType.COUNT);
        allowed.put("bad key", MetricType.COUNT);
        Aggregator aggregator =
                Aggregator.builder(client()).allowList(allowed).manualFlush(true).build();
        assertEquals(1, aggregator.configProblems().size());
        assertTrue(aggregator.configProblems().get(0).contains("bad key"));
        aggregator.increment("good.key");
        accept(1);
        FlushReport first = aggregator.close(FIVE);
        FlushReport second = aggregator.close(FIVE);
        assertSame(first, second);
        assertEquals(1, transport.requests().size());
        assertEquals(1, first.requests());
        assertEquals(1, first.configProblems().size());
        aggregator.increment("good.key");
        assertEquals(1, transport.requests().size());
    }

    @Test
    void a16ARemovalRefusedWhileTheJvmShutsDownIsIgnored() {
        ShutdownHooks.use(
                new ShutdownHooks.Registry() {
                    @Override
                    public void add(Thread hook) {}

                    @Override
                    public boolean remove(Thread hook) {
                        throw new IllegalStateException("Shutdown in progress");
                    }
                });
        try {
            Aggregator aggregator = Aggregator.builder(client()).build();
            aggregator.increment("a");
            accept(1);
            FlushReport report = aggregator.close(FIVE);
            assertEquals(1, report.requests());
            assertEquals(1, report.bucketsSent());
        } finally {
            ShutdownHooks.use(null);
        }
    }

    @Test
    void f3AnAssertionOnAMissingKeyIsAnAssertionError() {
        FakeAggregator fake = new FakeAggregator();
        fake.assertNothingRecorded();
        assertThrows(AssertionError.class, () -> fake.assertIncremented("missing"));
        assertThrows(AssertionError.class, () -> fake.assertGaugeSet("missing"));
        fake.increment("x", 2);
        fake.gauge("g", 1.5);
        fake.assertIncremented("x", 2);
        fake.assertGaugeSet("g", 1.5);
        assertThrows(AssertionError.class, () -> fake.assertIncremented("x", 3));
        assertThrows(AssertionError.class, fake::assertNothingRecorded);
        Aggregator asInterface = fake;
        assertEquals("flushed", asInterface.flush(FIVE).status());
    }

    @Test
    void theStatusTableStopsOrDropsPerFailure() {
        Aggregator aggregator = manual();
        aggregator.increment("a");
        transport.enqueue(
                MockTransport.answer(302, Map.of("location", List.of("https://x.example/")), ""));
        assertEquals("redirect", aggregator.flush(FIVE).stopReason().orElseThrow());
        transport.enqueueFailure(new ApiConnectionException("down", null, false, false, false));
        assertEquals("transport", aggregator.flush(FIVE).stopReason().orElseThrow());
        transport.enqueue(MockTransport.problem(500, "{\"title\":\"x\"}"));
        assertEquals("internal", aggregator.flush(FIVE).stopReason().orElseThrow());
        transport.enqueue(MockTransport.problem(403, "{\"title\":\"x\"}"));
        assertEquals("auth", aggregator.flush(FIVE).stopReason().orElseThrow());
    }

    @Test
    void aMissingTokenIsAConfigProblemOfTheRunNeverThrown() {
        WatchTower15Client bare =
                WatchTower15Client.builder().transport(transport).clock(clock).build();
        Aggregator aggregator = Aggregator.builder(bare).manualFlush(true).build();
        aggregator.increment("a");
        FlushReport report = aggregator.flush(FIVE);
        assertEquals("config", report.stopReason().orElseThrow());
        assertEquals(0, report.requests());
    }

    @Test
    void theHeartbeatIsAddedOncePerMinute() {
        Aggregator aggregator =
                Aggregator.builder(client()).heartbeat("app.alive").manualFlush(true).build();
        accept(1);
        FlushReport first = aggregator.flush(FIVE);
        assertTrue(first.heartbeatAdded());
        assertEquals(
                "app.alive",
                points(transport.requests().get(0)).get(0).asObject().get("metric").asString());
        assertFalse(aggregator.flush(FIVE).heartbeatAdded());
        clock.advance(Duration.ofSeconds(60));
        accept(1);
        assertTrue(aggregator.flush(FIVE).heartbeatAdded());
        assertEquals(2, transport.requests().size());
    }
}
