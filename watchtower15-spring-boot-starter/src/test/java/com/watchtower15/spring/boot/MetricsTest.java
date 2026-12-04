package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.http.HttpTransport;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.micrometer.WatchTower15MeterRegistry;
import com.watchtower15.testing.MockTransport;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** SB9 and SB12: the Micrometer registry's conditions and the one-key-one-pipe refusal. */
class MetricsTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                MetricsAutoConfiguration.class,
                                CompositeMeterRegistryAutoConfiguration.class,
                                WatchTower15AutoConfiguration.class,
                                WatchTower15MicrometerAutoConfiguration.class))
                .withBean(HttpTransport.class, MockTransport::new)
                .withBean("simple", MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues(
                        "WT15_API_KEY=",
                        "WT15_METRICS_TOKEN=",
                        "WT15_LOGS_TOKEN=",
                        "watchtower15.metrics-token=wt15ms_" + HEX);
    }

    private static boolean compositeHoldsOurs(
            org.springframework.context.ApplicationContext context) {
        CompositeMeterRegistry composite = context.getBean(CompositeMeterRegistry.class);
        return composite.getRegistries().stream()
                .anyMatch(r -> r instanceof WatchTower15MeterRegistry);
    }

    @Test
    void sb9MetersSetEmptyAndExportSwitchedOff() {
        runner().withPropertyValues(
                        "watchtower15.micrometer.meters[0].name=app.requests",
                        "watchtower15.micrometer.meters[0].key=app_requests")
                .run(context -> {
                    assertEquals(null, context.getStartupFailure());
                    assertEquals(1, context.getBeansOfType(WatchTower15MeterRegistry.class).size());
                    assertTrue(compositeHoldsOurs(context));
                });
        runner().run(context ->
                assertEquals(0, context.getBeansOfType(WatchTower15MeterRegistry.class).size()));
        runner().withPropertyValues(
                        "watchtower15.micrometer.meters[0].name=app.requests",
                        "management.defaults.metrics.export.enabled=false")
                .run(context ->
                        assertEquals(
                                0, context.getBeansOfType(WatchTower15MeterRegistry.class).size()));
    }

    @Test
    void sb12AKeyBothCountedAndSelectedWarnsOnceAndTheAggregatorKeepsIt() {
        try (Warnings warnings = Warnings.capture()) {
            runner().withPropertyValues(
                            "watchtower15.metrics.keys.app_requests=count",
                            "watchtower15.micrometer.meters[0].name=app.requests",
                            "watchtower15.micrometer.meters[0].key=app_requests")
                    .run(context -> {
                        Aggregator aggregator = context.getBean(Aggregator.class);
                        assertTrue(aggregator.isEnabled());
                        WatchTower15MeterRegistry registry =
                                context.getBean(WatchTower15MeterRegistry.class);
                        assertEquals(1, registry.configProblems().size());
                        long named =
                                warnings.messages().stream()
                                        .filter(m -> m.contains("app_requests"))
                                        .count();
                        assertEquals(1, named, warnings.messages().toString());
                    });
        }
    }
}
