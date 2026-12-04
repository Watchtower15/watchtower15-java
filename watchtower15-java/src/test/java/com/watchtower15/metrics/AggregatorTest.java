package com.watchtower15.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.SdkClock;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.internal.ShutdownHooks;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** A1 to A4 and A11 to A14: buckets, the flusher, frozen keys and the manual mode. */
class AggregatorTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final Instant START = Instant.parse("2026-12-04T12:00:00Z");
    private static final Duration FIVE = Duration.ofSeconds(5);

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock(START);

    private WatchTower15Client client(SdkClock sdkClock) {
        return WatchTower15Client.builder()
                .metricsToken("wt15ms_" + HEX)
                .transport(transport)
                .clock(sdkClock)
                .build();
    }

    private Aggregator manual() {
        return Aggregator.builder(client(clock)).manualFlush(true).build();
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

    private static String key(MockTransport.Recorded request) {
        return request.headers().get("Idempotency-Key").get(0);
    }

    @Test
    void a1SixtyFourThreadsGiveTheExactSum() throws Exception {
        Aggregator aggregator = manual();
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 64; t++) {
            Thread thread =
                    new Thread(() -> {
                        for (int i = 0; i < 1000; i++) {
                            aggregator.increment("jobs.done");
                        }
                    });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        accept(1);
        FlushReport report = aggregator.flush(FIVE);
        assertEquals(1, report.requests());
        List<JsonValue> sent = points(transport.requests().get(0));
        assertEquals(1, sent.size());
        assertEquals(64_000L, sent.get(0).asObject().get("value").asLong());
        assertEquals("count", sent.get(0).asObject().get("metric_type").asString());
    }

    @Test
    void a2AWriteAfterItsBucketEndedIsCountedAsLate() {
        AtomicInteger calls = new AtomicInteger();
        SdkClock scripted =
                new SdkClock() {
                    @Override
                    public Instant now() {
                        return calls.getAndIncrement() == 0 ? START : START.plusSeconds(66);
                    }

                    @Override
                    public long nanoTime() {
                        return 0;
                    }

                    @Override
                    public void sleep(Duration duration) {}

                    @Override
                    public CompletableFuture<Void> delay(Duration duration) {
                        return CompletableFuture.completedFuture(null);
                    }
                };
        Aggregator aggregator = Aggregator.builder(client(scripted)).manualFlush(true).build();
        aggregator.increment("late.one");
        FlushReport report = aggregator.flushClosed();
        assertEquals(1L, report.errors().get("late_write"));
        assertEquals(0, report.requests());
    }

    @Test
    void a3TwoClosedBucketsGoOldestFirst() {
        Aggregator aggregator = manual();
        aggregator.increment("orders");
        clock.advance(Duration.ofSeconds(60));
        aggregator.increment("orders");
        aggregator.increment("orders");
        clock.advance(Duration.ofSeconds(66));
        accept(2);
        FlushReport report = aggregator.flushClosed();
        assertEquals(2, report.requests());
        assertEquals(2, report.bucketsSent());
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(1L, points(sent.get(0)).get(0).asObject().get("value").asLong());
        assertEquals(2L, points(sent.get(1)).get(0).asObject().get("value").asLong());
        assertTrue(
                points(sent.get(0)).get(0).asObject().get("recorded_at").asLong()
                        < points(sent.get(1)).get(0).asObject().get("recorded_at").asLong());
    }

    @Test
    void a4AFailedChunkIsResentWithTheSameBytesAndKey() {
        Aggregator aggregator = manual();
        aggregator.increment("orders", 5);
        clock.advance(Duration.ofSeconds(130));
        transport.enqueue(MockTransport.problem(503, "{\"title\":\"down\"}"));
        FlushReport first = aggregator.flushClosed();
        assertEquals("internal", first.stopReason().orElseThrow());
        accept(1);
        FlushReport second = aggregator.flushClosed();
        assertEquals(1, second.bucketsSent());
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        assertEquals(sent.get(0).body(), sent.get(1).body());
        assertEquals(key(sent.get(0)), key(sent.get(1)));
        assertTrue(key(sent.get(0)).startsWith("wt15agg-"));
    }

    @Test
    void a11NoThreadAndNoHookBeforeTheFirstWrite() throws Exception {
        List<Thread> hooks = new CopyOnWriteArrayList<>();
        ShutdownHooks.use(
                new ShutdownHooks.Registry() {
                    @Override
                    public void add(Thread hook) {
                        hooks.add(hook);
                    }

                    @Override
                    public boolean remove(Thread hook) {
                        return hooks.remove(hook);
                    }
                });
        try {
            Aggregator aggregator = Aggregator.builder(client(clock)).build();
            assertFalse(flusherAlive());
            assertTrue(hooks.isEmpty());
            aggregator.increment("a");
            assertTrue(flusherAlive());
            assertEquals(1, hooks.size());
            accept(1);
            aggregator.close(FIVE);
            assertTrue(hooks.isEmpty());
            for (int i = 0; i < 100 && flusherAlive(); i++) {
                Thread.sleep(20);
            }
            assertFalse(flusherAlive());
        } finally {
            ShutdownHooks.use(null);
        }
    }

    private static boolean flusherAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> t.getName().equals("watchtower15-metrics-flusher") && t.isAlive());
    }

    @Test
    void a12TenThousandAndOneKeysKeepTenThousand() {
        Aggregator aggregator = manual();
        for (int i = 0; i <= 10_000; i++) {
            aggregator.increment("key" + i);
        }
        accept(10);
        FlushReport report = aggregator.flush(FIVE);
        assertEquals(1L, report.errors().get("too_many_keys"));
        assertEquals(10, report.requests());
        int total = 0;
        for (MockTransport.Recorded r : transport.requests()) {
            total += points(r).size();
        }
        assertEquals(10_000, total);
    }

    @Test
    void a13EachFlushFreezesItsDeltaUnderANewKey() {
        Aggregator aggregator = manual();
        aggregator.increment("hits", 3);
        accept(2);
        aggregator.flush(FIVE);
        aggregator.increment("hits", 4);
        aggregator.flush(FIVE);
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        assertEquals(3L, points(sent.get(0)).get(0).asObject().get("value").asLong());
        assertEquals(4L, points(sent.get(1)).get(0).asObject().get("value").asLong());
        assertNotEquals(key(sent.get(0)), key(sent.get(1)));
    }

    @Test
    void a14ManualFlushStartsNoThreadAndNoHook() {
        List<Thread> hooks = new CopyOnWriteArrayList<>();
        ShutdownHooks.use(
                new ShutdownHooks.Registry() {
                    @Override
                    public void add(Thread hook) {
                        hooks.add(hook);
                    }

                    @Override
                    public boolean remove(Thread hook) {
                        return hooks.remove(hook);
                    }
                });
        try {
            Aggregator aggregator = manual();
            aggregator.increment("a");
            aggregator.gauge("g", 1.5);
            assertFalse(flusherAlive());
            assertTrue(hooks.isEmpty());
            FlushReport report = aggregator.flushClosed();
            assertEquals("flushed", report.status());
            assertEquals(0, report.requests());
            assertNull(report.stopReason().orElse(null));
        } finally {
            ShutdownHooks.use(null);
        }
    }
}
