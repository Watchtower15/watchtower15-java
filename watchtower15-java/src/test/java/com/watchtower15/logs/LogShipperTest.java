package com.watchtower15.logs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.ingest.LogLine;
import com.watchtower15.internal.ShutdownHooks;
import com.watchtower15.internal.logs.LogReports;
import com.watchtower15.internal.logs.LogState;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** L1 to L6, L14 and L15: the pipe's queue, bounds, stops, holds, reports and close. */
class LogShipperTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final Instant START = Instant.parse("2026-12-04T12:00:00Z");

    private MockTransport transport = new MockTransport();
    private FakeClock clock = new FakeClock(START);

    @BeforeEach
    void fresh() {
        LogState.reset();
        transport = new MockTransport();
        clock = new FakeClock(START);
    }

    @AfterEach
    void restore() {
        LogState.reset();
        LogReports.use(null);
        ShutdownHooks.use(null);
    }

    private WatchTower15Client client() {
        return WatchTower15Client.builder()
                .logsToken("wt15ls_" + HEX)
                .transport(transport)
                .clock(clock)
                .build();
    }

    private LogShipper manual() {
        return LogShipper.builder(client()).manualFlush(true).build();
    }

    private void accept(int times) {
        for (int i = 0; i < times; i++) {
            transport.enqueue(
                    MockTransport.json(
                            200,
                            "{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                    + "\"batch_id\":\"b\",\"lines\":1},\"request_id\":\"r\","
                                    + "\"timestamp\":0}"));
        }
    }

    private static LogLine line(int i) {
        return LogLine.of("line " + i);
    }

    private static void offer(LogShipper shipper, int n) {
        for (int i = 0; i < n; i++) {
            assertTrue(shipper.offer(line(i)));
        }
    }

    private static String key(MockTransport.Recorded request) {
        return request.headers().get("Idempotency-Key").get(0);
    }

    @Test
    void l1AVolumeStopLastsAnHourAtMostAndDropsMeanwhile() {
        LogShipper shipper = manual();
        long resumes = START.plus(Duration.ofDays(3)).toEpochMilli();
        transport.enqueue(
                MockTransport.json(
                        429,
                        "{\"status\":\"failure\",\"data\":{\"code\":\"log_volume_limit_reached\","
                                + "\"resumes_at\":"
                                + resumes
                                + "}}"));
        offer(shipper, 1);
        LogFlushReport report = shipper.flush();
        assertEquals("volume_limit", report.failure().orElseThrow());
        assertEquals(1L, report.notSent().get("volume_limit"));
        assertFalse(shipper.offer(line(1)));
        clock.advance(Duration.ofMinutes(59));
        assertFalse(shipper.offer(line(2)));
        LogFlushReport meanwhile = shipper.flush();
        assertEquals(2L, meanwhile.notSent().get("volume_limit"));
        clock.advance(Duration.ofMinutes(2));
        assertTrue(shipper.offer(line(3)));
    }

    @Test
    void l2AConnectionFailureA503AndA403EachHoldSixtySeconds() {
        for (int kind = 0; kind < 3; kind++) {
            LogState.reset();
            transport = new MockTransport();
            clock = new FakeClock(START);
            LogShipper shipper = manual();
            if (kind == 0) {
                for (int i = 0; i < 2; i++) {
                    transport.enqueueFailure(
                            new ApiConnectionException("down", null, false, false, false));
                }
            } else if (kind == 1) {
                for (int i = 0; i < 2; i++) {
                    transport.enqueue(MockTransport.problem(503, "{\"title\":\"x\"}"));
                }
            } else {
                transport.enqueue(MockTransport.problem(403, "{\"title\":\"x\"}"));
            }
            offer(shipper, 1);
            assertTrue(shipper.flush().failure().isPresent(), "kind " + kind);
            assertFalse(shipper.offer(line(1)), "held, kind " + kind);
            clock.advance(Duration.ofSeconds(59));
            assertFalse(shipper.offer(line(2)));
            assertEquals(2L, shipper.flush().notSent().get("held"));
            clock.advance(Duration.ofSeconds(2));
            assertTrue(shipper.offer(line(3)), "open again, kind " + kind);
        }
    }

    @Test
    void l3AThrottleWithRetryAfterIsRetriedOnceWithTheSameKey() {
        transport.enqueue(
                MockTransport.answer(
                        429,
                        Map.of(
                                "content-type", List.of("application/json"),
                                "retry-after", List.of("1")),
                        "{\"status\":\"failure\",\"data\":{\"code\":\"rate_limited\"}}"));
        accept(1);
        LogShipper shipper = manual();
        offer(shipper, 3);
        LogFlushReport report = shipper.flush();
        assertEquals(3, report.linesSent());
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        assertEquals(key(sent.get(0)), key(sent.get(1)));
    }

    @Test
    void l4AFullQueueDropsTheNewLineAsOverflow() {
        LogShipper shipper = manual();
        offer(shipper, 10_000);
        assertFalse(shipper.offer(line(10_000)));
        accept(10);
        LogFlushReport report = shipper.flush();
        assertEquals(1L, report.notSent().get("overflow"));
        assertEquals(10_000, report.linesSent());
        assertEquals(10, report.requests());
    }

    @Test
    void l5TwentyFiveHundredLinesAreThreePushes() {
        LogShipper shipper = manual();
        offer(shipper, 2500);
        accept(3);
        LogFlushReport report = shipper.flush();
        assertEquals(3, transport.requests().size());
        assertEquals(2500, report.linesSent());
    }

    @Test
    void l6AFailureIsReportedOnceAMinute() {
        List<String> warnings = new CopyOnWriteArrayList<>();
        LogReports.use(warnings::add);
        LogShipper shipper = manual();
        transport.enqueue(MockTransport.problem(422, "{\"title\":\"x\"}"));
        offer(shipper, 1);
        shipper.flush();
        assertEquals(1, warnings.size());
        clock.advance(Duration.ofSeconds(10));
        transport.enqueue(MockTransport.problem(422, "{\"title\":\"x\"}"));
        offer(shipper, 1);
        shipper.flush();
        assertEquals(1, warnings.size());
        clock.advance(Duration.ofSeconds(61));
        transport.enqueue(MockTransport.problem(422, "{\"title\":\"x\"}"));
        offer(shipper, 1);
        shipper.flush();
        assertEquals(2, warnings.size());
        assertTrue(warnings.get(1).contains("1 more"));
    }

    @Test
    void l14ManualFlushStartsNoThreadAndSendsInThreePushes() {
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
        LogShipper shipper = manual();
        offer(shipper, 2500);
        assertFalse(shipperAlive());
        assertTrue(hooks.isEmpty());
        accept(3);
        LogFlushReport report = shipper.flush();
        assertEquals(3, transport.requests().size());
        assertEquals(2500, report.linesSent());
        assertTrue(report.notSent().isEmpty());
        assertSame(report, shipper.lastFlushReport());
    }

    @Test
    void l15ClosingWhileTheJvmShutsDownSendsTheLinesAndThrowsNothing() {
        ShutdownHooks.use(
                new ShutdownHooks.Registry() {
                    @Override
                    public void add(Thread hook) {}

                    @Override
                    public boolean remove(Thread hook) {
                        throw new IllegalStateException("Shutdown in progress");
                    }
                });
        LogShipper shipper = LogShipper.builder(client()).build();
        offer(shipper, 300);
        accept(1);
        LogFlushReport report = shipper.close(Duration.ofSeconds(3));
        assertEquals(300, report.linesSent());
        assertSame(report, shipper.close(Duration.ofSeconds(3)));
        assertFalse(shipper.offer(line(1)));
    }

    @Test
    void aStreamThatIsInvalidLeavesStreamNameOut() {
        accept(2);
        LogShipper good = LogShipper.builder(client()).stream("app/web").manualFlush(true).build();
        good.offer(line(1));
        good.flush();
        LogShipper bad =
                LogShipper.builder(client()).stream("bad stream!").manualFlush(true).build();
        bad.offer(line(1));
        bad.flush();
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals("app/web", firstLine(sent.get(0)).get("stream_name").asString());
        assertFalse(firstLine(sent.get(1)).has("stream_name"));
    }

    private static com.watchtower15.JsonObject firstLine(MockTransport.Recorded r) {
        return JsonValue.parse(r.body())
                .asObject()
                .get("lines")
                .asArray()
                .items()
                .get(0)
                .asObject();
    }

    private static boolean shipperAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> t.getName().equals("watchtower15-logs-shipper") && t.isAlive());
    }
}
