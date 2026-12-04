package com.watchtower15.micrometer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.testing.MockTransport;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.step.RegistryProbe;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** M9 to M11: the step's publish, its stamps, a resend and the report. */
class PublishTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private final MockTransport transport = new MockTransport();
    private final MockClock clock = new MockClock();

    private WatchTower15MeterRegistry registry() {
        clock.add(Duration.ofMinutes(100));
        WatchTower15Client client =
                WatchTower15Client.builder()
                        .metricsToken("wt15ms_" + HEX)
                        .transport(transport)
                        .build();
        return WatchTower15MeterRegistry.builder(client)
                .clock(clock)
                .meter(MeterSelection.named("orders.shipped"))
                .build();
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

    private static long stamp(MockTransport.Recorded request) {
        return JsonValue.parse(request.body())
                .asObject()
                .get("points")
                .asArray()
                .items()
                .get(0)
                .asObject()
                .get("recorded_at")
                .asLong();
    }

    private static long value(MockTransport.Recorded request) {
        return JsonValue.parse(request.body())
                .asObject()
                .get("points")
                .asArray()
                .items()
                .get(0)
                .asObject()
                .get("value")
                .asLong();
    }

    @Test
    void m9CloseMidStepSendsTheCompletedStepThenThePartialOne() {
        WatchTower15MeterRegistry registry = registry();
        Counter counter = registry.counter("orders.shipped");
        counter.increment(3);
        clock.add(Duration.ofSeconds(60));
        RegistryProbe.rollover(registry);
        counter.increment(2);
        accept(2);
        registry.close();
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(
                2,
                sent.size(),
                sent.stream().map(r -> stamp(r) + "=" + value(r)).toList().toString());
        assertEquals(100 * 60_000L, stamp(sent.get(0)));
        assertEquals(3L, value(sent.get(0)));
        assertEquals(101 * 60_000L, stamp(sent.get(1)));
        assertEquals(2L, value(sent.get(1)));
    }

    @Test
    void m9CloseAfterTheCompletedStepWasPublishedSendsOnlyThePartialStep() throws Exception {
        WatchTower15MeterRegistry registry = registry();
        Counter counter = registry.counter("orders.shipped");
        counter.increment(3);
        clock.add(Duration.ofSeconds(60));
        RegistryProbe.rollover(registry);
        counter.increment(2);
        accept(2);
        registry.publish();
        RegistryProbe.scheduledPublishStartedAt(registry, clock.wallTime());
        assertEquals(1, transport.requests().size());
        registry.close();
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        assertEquals(101 * 60_000L, stamp(sent.get(1)));
        assertEquals(2L, value(sent.get(1)));
    }

    @Test
    void m9ASecondScheduledPublishInsideOneStepSendsNothing() {
        WatchTower15MeterRegistry registry = registry();
        Counter counter = registry.counter("orders.shipped");
        counter.increment(3);
        clock.add(Duration.ofSeconds(60));
        accept(2);
        registry.publish();
        registry.publish();
        assertEquals(1, transport.requests().size());
    }

    @Test
    void m10AFailedPublishIsResentWithTheSameKeyAtTheNext() {
        WatchTower15MeterRegistry registry = registry();
        Counter counter = registry.counter("orders.shipped");
        counter.increment(3);
        clock.add(Duration.ofSeconds(60));
        transport.enqueue(MockTransport.problem(503, "{\"title\":\"down\"}"));
        registry.publish();
        assertEquals(
                "internal", registry.lastFlushReport().orElseThrow().stopReason().orElseThrow());
        clock.add(Duration.ofSeconds(60));
        accept(1);
        registry.publish();
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        assertEquals(
                sent.get(0).headers().get("Idempotency-Key"),
                sent.get(1).headers().get("Idempotency-Key"));
        assertEquals(sent.get(0).body(), sent.get(1).body());
        assertEquals(1, registry.lastFlushReport().orElseThrow().bucketsSent());
    }

    @Test
    void m11LastFlushReportIsThePublishesReport() {
        WatchTower15MeterRegistry registry = registry();
        assertTrue(registry.lastFlushReport().isEmpty());
        registry.counter("orders.shipped").increment(4);
        clock.add(Duration.ofSeconds(60));
        accept(1);
        registry.publish();
        var report = registry.lastFlushReport().orElseThrow();
        assertEquals(1, report.requests());
        assertEquals(1, report.bucketsSent());
        assertEquals("flushed", report.status());
    }
}
