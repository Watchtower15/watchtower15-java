package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.logs.LogShipper;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.micrometer.WatchTower15MeterRegistry;
import com.watchtower15.spring.boot.test.AutoConfigureWatchTower15Fake;
import com.watchtower15.testing.FakeAggregator;
import com.watchtower15.testing.FakeClient;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;

/** SB10: <code>@AutoConfigureWatchTower15Fake</code> under <code>@SpringBootTest</code>. */
class FakeModeTest {
    /** An application bean that takes an aggregator. */
    static final class Service {
        final Aggregator aggregator;

        Service(Aggregator aggregator) {
            this.aggregator = aggregator;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({
        MetricsAutoConfiguration.class,
        CompositeMeterRegistryAutoConfiguration.class,
        WatchTower15FakeAutoConfiguration.class,
        WatchTower15AutoConfiguration.class,
        WatchTower15LogsAutoConfiguration.class,
        WatchTower15MicrometerAutoConfiguration.class
    })
    static class App {
        @Bean
        Service service(Aggregator aggregator) {
            return new Service(aggregator);
        }
    }

    @Nested
    @SpringBootTest(
            classes = App.class,
            properties = {
                "WT15_API_KEY=",
                "WT15_METRICS_TOKEN=",
                "WT15_LOGS_TOKEN=",
                "watchtower15.micrometer.meters[0].name=app.requests"
            })
    @AutoConfigureWatchTower15Fake
    @DirtiesContext
    class WithBootsMetricsExportOff {
        @Autowired ApplicationContext context;
        @Autowired Service service;
        @Autowired LogShipper shipper;

        @Test
        void theFakesStandInAndNothingIsSent() {
            FakeClient client = context.getBean(FakeClient.class);
            assertSame(client, context.getBean(WatchTower15Client.class));
            FakeAggregator aggregator = context.getBean(FakeAggregator.class);
            assertSame(aggregator, service.aggregator);
            aggregator.increment("sb10.key");
            aggregator.assertIncremented("sb10.key", 1);
            LoggerFactory.getLogger("sb10").info("a line for the fake");
            shipper.flush();
            assertEquals(1, client.pushedLines().size(), client.pushedLines().toString());
            assertTrue(context.getBeansOfType(WatchTower15MeterRegistry.class).isEmpty());
        }
    }

    @Nested
    @SpringBootTest(
            classes = App.class,
            properties = {
                "WT15_API_KEY=",
                "WT15_METRICS_TOKEN=",
                "WT15_LOGS_TOKEN=",
                "watchtower15.micrometer.meters[0].name=app.requests"
            })
    @AutoConfigureWatchTower15Fake
    @AutoConfigureMetrics
    @DirtiesContext
    class WithAutoConfigureMetrics {
        @Autowired ApplicationContext context;

        @Test
        void theRegistryWritesIntoTheFakeToo() {
            WatchTower15MeterRegistry registry = context.getBean(WatchTower15MeterRegistry.class);
            FakeClient client = context.getBean(FakeClient.class);
            registry.counter("app.requests").increment(3);
            assertFalse(context.getBeansOfType(MeterRegistry.class).isEmpty());
            assertTrue(client.pushedPoints().isEmpty(), "nothing is pushed before a step ends");
            assertTrue(registry.configProblems().isEmpty());
        }
    }
}
