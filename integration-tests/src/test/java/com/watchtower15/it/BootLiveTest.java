package com.watchtower15.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.metrics.FlushReport;
import com.watchtower15.spring.boot.WatchTower15AutoConfiguration;
import com.watchtower15.spring.boot.WatchTower15LogsAutoConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** V14: a Spring Boot context with the starter, the suite's transport as its bean. */
class BootLiveTest {
    private static final String RUN = Live.run();

    @Test
    void v14TheStarterShipsTheMetricAndTheLineAndItsFinalReportComesBack() {
        WatchTower15Client c = Live.client();
        Live.busy(
                "V14",
                () ->
                        c.ingest()
                                .metrics()
                                .push(
                                        List.of(
                                                MetricPoint.builder()
                                                        .metric("sdk.it.java.agg")
                                                        .metricType(
                                                                com.watchtower15.api.models
                                                                        .MetricType.of("count"))
                                                        .value(1)
                                                        .build()),
                                        "sdk-it-java-boot-" + RUN));
        String line = "sdk-it-java " + RUN + " from the starter";
        AtomicReference<Aggregator> bean = new AtomicReference<>();
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                WatchTower15AutoConfiguration.class,
                                WatchTower15LogsAutoConfiguration.class))
                .withBean(HttpTransport.class, Live::transport)
                .withPropertyValues(
                        "watchtower15.api-key=" + Live.env("WT15_API_KEY"),
                        "watchtower15.metrics-token=" + Live.env("WT15_METRICS_TOKEN"),
                        "watchtower15.logs-token=" + Live.env("WT15_LOGS_TOKEN"),
                        "watchtower15.api-url=" + Live.env("WT15_API_URL"),
                        "watchtower15.ingest-url=" + Live.env("WT15_INGEST_URL"),
                        "watchtower15.metrics.keys[sdk.it.java.agg]=count",
                        "watchtower15.logs.stream=" + Live.STREAM)
                .run(context -> {
                    assertEquals(null, context.getStartupFailure());
                    context.getBean(WatchTower15Client.class).me();
                    Aggregator aggregator = context.getBean(Aggregator.class);
                    bean.set(aggregator);
                    aggregator.increment("sdk.it.java.agg");
                    LoggerFactory.getLogger("v14").warn(line);
                });
        FlushReport report = bean.get().close(Duration.ofSeconds(10));
        LiveSuiteTest.checkFinal(report);
        List<String> found =
                Live.until(
                        () -> LiveSuiteTest.searchLogs(c, RUN + " from the starter"),
                        m -> LiveSuiteTest.count(m, "from the starter") > 0);
        assertTrue(LiveSuiteTest.count(found, "from the starter") > 0, found.toString());
    }
}
