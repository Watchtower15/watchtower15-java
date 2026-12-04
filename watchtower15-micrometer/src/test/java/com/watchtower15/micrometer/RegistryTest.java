package com.watchtower15.micrometer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.testing.FakeClient;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** M1 to M8: the allow-list, the selections and the step's points. */
class RegistryTest {
    private static final Instant STAMP = Instant.parse("2026-12-04T12:00:00Z");

    private final MockClock clock = new MockClock();
    private final WatchTower15Client client = new FakeClient();

    private WatchTower15MeterRegistry registry(MeterSelection... selections) {
        WatchTower15MeterRegistry.Builder builder =
                WatchTower15MeterRegistry.builder(client).clock(clock).start(false);
        for (MeterSelection s : selections) {
            builder.meter(s);
        }
        return builder.build();
    }

    private void step() {
        clock.add(Duration.ofSeconds(60));
    }

    private static Map<String, Double> byKey(List<MetricPoint> points) {
        return points.stream()
                .collect(Collectors.toMap(p -> p.metric(), p -> p.value(), (a, b) -> a));
    }

    @Test
    void m1NoSelectionMakesEveryMeterANoOp() {
        WatchTower15MeterRegistry registry = registry();
        Counter counter = registry.counter("jvm.gc.pause.count");
        counter.increment(5);
        Gauge.builder("jvm.memory.used", () -> 7.0).register(registry);
        Timer.builder("http.server.requests").register(registry).record(Duration.ofMillis(5));
        step();
        assertTrue(registry.getMeters().isEmpty());
        assertTrue(registry.collect(STAMP).isEmpty());
    }

    @Test
    void m2ACounterSelectedSendsItsStepsIncreaseStamped() {
        WatchTower15MeterRegistry registry = registry(MeterSelection.named("orders.shipped"));
        Counter counter = registry.counter("orders.shipped");
        counter.increment(3);
        counter.increment();
        step();
        List<MetricPoint> points = registry.collect(STAMP);
        assertEquals(1, points.size());
        MetricPoint point = points.get(0);
        assertEquals("orders.shipped", point.metric());
        assertEquals("count", java.util.Objects.requireNonNull(point.metricType()).value());
        assertEquals(4.0, point.value());
        assertEquals(STAMP, point.recordedAt());
        assertTrue(point.isIntegral());
    }

    @Test
    void m3ThreeUrisAreSummedIntoOneCountOneMeanAndOneMax() {
        WatchTower15MeterRegistry registry =
                registry(
                        MeterSelection.named("http.server.requests")
                                .key("billing.http")
                                .statistics(
                                        MeterStatistic.COUNT,
                                        MeterStatistic.MEAN,
                                        MeterStatistic.MAX));
        Timer a = Timer.builder("http.server.requests").tag("uri", "/a").register(registry);
        Timer b = Timer.builder("http.server.requests").tag("uri", "/b").register(registry);
        Timer c = Timer.builder("http.server.requests").tag("uri", "/c").register(registry);
        a.record(Duration.ofMillis(100));
        b.record(Duration.ofMillis(200));
        b.record(Duration.ofMillis(300));
        c.record(Duration.ofMillis(600));
        step();
        Map<String, Double> points = byKey(registry.collect(STAMP));
        assertEquals(
                Set3.of("billing.http.count", "billing.http.mean", "billing.http.max"),
                points.keySet());
        assertEquals(4.0, points.get("billing.http.count"));
        assertEquals(300.0, java.util.Objects.requireNonNull(points.get("billing.http.mean")), 0.5);
        assertEquals(600.0, java.util.Objects.requireNonNull(points.get("billing.http.max")), 1.0);
    }

    @Test
    void m4ATagFilterSumsOnlyTheMatchingSeries() {
        WatchTower15MeterRegistry registry =
                registry(
                        MeterSelection.named("http.server.requests")
                                .key("billing.http.errors")
                                .tag("outcome", "SERVER_ERROR"));
        Timer ok =
                Timer.builder("http.server.requests").tag("outcome", "SUCCESS").register(registry);
        Timer bad =
                Timer.builder("http.server.requests")
                        .tag("outcome", "SERVER_ERROR")
                        .tag("uri", "/x")
                        .register(registry);
        Timer bad2 =
                Timer.builder("http.server.requests")
                        .tag("outcome", "SERVER_ERROR")
                        .tag("uri", "/y")
                        .register(registry);
        ok.record(Duration.ofMillis(1));
        ok.record(Duration.ofMillis(1));
        bad.record(Duration.ofMillis(1));
        bad2.record(Duration.ofMillis(1));
        bad2.record(Duration.ofMillis(1));
        step();
        Map<String, Double> points = byKey(registry.collect(STAMP));
        assertEquals(Set3.of("billing.http.errors.count"), points.keySet());
        assertEquals(3.0, points.get("billing.http.errors.count"));
    }

    @Test
    void m5TwoSelectionsOnOneKeyDisableTheSecondAndReportIt() {
        WatchTower15MeterRegistry registry =
                registry(
                        MeterSelection.named("a.requests").key("shared"),
                        MeterSelection.named("b.requests").key("shared"));
        assertEquals(1, registry.configProblems().size());
        assertTrue(registry.configProblems().get(0).contains("shared"));
        registry.counter("a.requests").increment(2);
        registry.counter("b.requests").increment(9);
        step();
        List<MetricPoint> points = registry.collect(STAMP);
        assertEquals(1, points.size());
        assertEquals(2.0, points.get(0).value());
    }

    @Test
    void m6AGaugeWithTwoSeriesIsSummedAndANaNGaugeSendsNothing() {
        WatchTower15MeterRegistry registry =
                registry(MeterSelection.named("queue.depth"), MeterSelection.named("queue.broken"));
        AtomicReference<Double> one = new AtomicReference<>(5.0);
        AtomicReference<Double> two = new AtomicReference<>(7.5);
        AtomicReference<Double> nan = new AtomicReference<>(Double.NaN);
        Gauge.builder("queue.depth", one, AtomicReference::get)
                .tag("queue", "a")
                .strongReference(true)
                .register(registry);
        Gauge.builder("queue.depth", two, AtomicReference::get)
                .tag("queue", "b")
                .strongReference(true)
                .register(registry);
        Gauge.builder("queue.broken", nan, AtomicReference::get)
                .strongReference(true)
                .register(registry);
        Map<String, Double> points = byKey(registry.collect(STAMP));
        assertEquals(Set3.of("queue.depth"), points.keySet());
        assertEquals(12.5, points.get("queue.depth"));
    }

    @Test
    void m7ALongTaskTimerSendsActiveAndAPercentileHistogramIsNeverSent() {
        WatchTower15MeterRegistry registry =
                registry(
                        MeterSelection.named("jobs.running").key("jobs"),
                        MeterSelection.named("http.server.requests").key("web"));
        LongTaskTimer tasks = LongTaskTimer.builder("jobs.running").register(registry);
        LongTaskTimer.Sample first = tasks.start();
        LongTaskTimer.Sample second = tasks.start();
        Timer timer =
                Timer.builder("http.server.requests")
                        .publishPercentileHistogram()
                        .publishPercentiles(0.5, 0.99)
                        .register(registry);
        timer.record(Duration.ofMillis(10));
        step();
        Map<String, Double> points = byKey(registry.collect(STAMP));
        assertEquals(2.0, points.get("jobs.active"));
        assertEquals(Set3.of("jobs.active", "web.count"), points.keySet());
        assertFalse(
                points.keySet().stream()
                        .anyMatch(k -> k.contains("percentile") || k.contains("bucket")));
        first.stop();
        second.stop();
    }

    @Test
    void m8AStepWithZeroEventsSendsNothingForCountMeanOrMax() {
        WatchTower15MeterRegistry registry =
                registry(
                        MeterSelection.named("http.server.requests")
                                .statistics(
                                        MeterStatistic.COUNT,
                                        MeterStatistic.MEAN,
                                        MeterStatistic.MAX),
                        MeterSelection.named("orders.shipped"),
                        MeterSelection.named("size").statistics(MeterStatistic.SUM));
        Timer.builder("http.server.requests").register(registry);
        registry.counter("orders.shipped");
        DistributionSummary.builder("size").register(registry);
        step();
        assertTrue(registry.collect(STAMP).isEmpty());
    }

    /** Sets of keys, kept short. */
    private static final class Set3 {
        static java.util.Set<String> of(String... keys) {
            return new java.util.HashSet<>(List.of(keys));
        }
    }
}
