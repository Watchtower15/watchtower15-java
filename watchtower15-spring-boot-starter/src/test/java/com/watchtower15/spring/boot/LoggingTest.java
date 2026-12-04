package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.testing.MockTransport;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.event.ContextRefreshedEvent;

/** SB7, SB8, SB14 and SB15: the appender of the logging system Spring Boot chose. */
class LoggingTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String LOGS = "wt15ls_" + HEX;
    private static final String NAME = "WatchTower15";

    private static MockTransport accepting() {
        MockTransport transport = new MockTransport();
        for (int i = 0; i < 4; i++) {
            transport.enqueue(
                    MockTransport.json(
                            200,
                            "{\"status\":\"success\",\"status_code\":200,\"data\":{\"accepted\":true,"
                                    + "\"batch_id\":\"b\",\"lines\":1},\"request_id\":\"r\","
                                    + "\"timestamp\":0}"));
        }
        return transport;
    }

    private static ApplicationContextRunner runner(MockTransport transport) {
        return new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                WatchTower15AutoConfiguration.class,
                                WatchTower15LogsAutoConfiguration.class))
                .withBean(HttpTransport.class, () -> transport)
                .withPropertyValues(
                        "WT15_API_KEY=",
                        "WT15_METRICS_TOKEN=",
                        "WT15_LOGS_TOKEN=",
                        "WT15_API_URL=",
                        "WT15_INGEST_URL=",
                        "watchtower15.logs-token=" + LOGS);
    }

    private static Logger logbackRoot() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        return ((LoggerContext) factory).getLogger(Logger.ROOT_LOGGER_NAME);
    }

    private static org.apache.logging.log4j.core.config.Configuration log4jConfig(
            ClassLoader loader) {
        return ((org.apache.logging.log4j.core.LoggerContext)
                        org.apache.logging.log4j.LogManager.getContext(loader, false))
                .getConfiguration();
    }

    private static long logPushes(MockTransport transport) {
        return transport.requests().stream().filter(r -> r.url().contains("log-sources")).count();
    }

    @Test
    void sb7LogbackActiveARefreshTwiceKeepsOneAppenderOnTheRoot() {
        MockTransport transport = accepting();
        runner(transport)
                .run(context -> {
                    assertNotNull(logbackRoot().getAppender(NAME));
                    context.publishEvent(new ContextRefreshedEvent(context));
                    List<String> found = new ArrayList<>();
                    logbackRoot()
                            .iteratorForAppenders()
                            .forEachRemaining(a -> found.add(a.getName()));
                    assertEquals(1, found.stream().filter(NAME::equals).count(), found.toString());
                    LoggerFactory.getLogger("sb7").info("hello from sb7");
                });
        assertNull(logbackRoot().getAppender(NAME), "detached when the context closed");
        assertEquals(1, logPushes(transport), transport.requests().toString());
    }

    @Test
    void sb8Log4j2ActiveWithLogbackExcludedAttachesTheLog4j2Appender() {
        MockTransport transport = accepting();
        try (Warnings warnings = Warnings.capture()) {
            ClassLoader loader = getClass().getClassLoader();
            new ApplicationContextRunner()
                    .withSystemProperties(
                            "org.springframework.boot.logging.LoggingSystem="
                                    + "org.springframework.boot.logging.log4j2.Log4J2LoggingSystem")
                    .withConfiguration(
                            AutoConfigurations.of(
                                    WatchTower15AutoConfiguration.class,
                                    WatchTower15LogsAutoConfiguration.class))
                    .withBean(HttpTransport.class, () -> transport)
                    .withPropertyValues(
                            "WT15_API_KEY=",
                            "WT15_METRICS_TOKEN=",
                            "WT15_LOGS_TOKEN=",
                            "watchtower15.logs-token=" + LOGS)
                    .run(context -> {
                        assertNotNull(
                                log4jConfig(loader).getAppender(NAME),
                                warnings.messages().toString());
                        assertNull(logbackRoot().getAppender(NAME));
                    });
            assertNull(log4jConfig(loader).getAppender(NAME), "detached when the context closed");
        }
    }

    @Test
    void sb14BothBackendsOnTheClassPathTheLogbackAppenderAloneIsAttached() {
        MockTransport transport = accepting();
        runner(transport)
                .run(context -> {
                    assertNotNull(logbackRoot().getAppender(NAME));
                    assertNull(log4jConfig(getClass().getClassLoader()).getAppender(NAME));
                    LoggerFactory.getLogger("sb14").info("one line");
                });
        assertEquals(1, logPushes(transport), transport.requests().toString());
    }

    @Test
    void sb15NoLoggingSystemOrAModuleMissingGivesOneWarnAndNoAppender() {
        MockTransport transport = accepting();
        try (Warnings warnings = Warnings.capture()) {
            runner(transport)
                    .withSystemProperties("org.springframework.boot.logging.LoggingSystem=none")
                    .run(context -> {
                        assertNull(logbackRoot().getAppender(NAME));
                        assertEquals(1, warnings.messages().size(), warnings.messages().toString());
                    });
        }
        try (Warnings warnings = Warnings.capture()) {
            runner(transport)
                    .withClassLoader(new FilteredClassLoader("com.watchtower15.logback"))
                    .run(context -> {
                        assertNull(logbackRoot().getAppender(NAME));
                        List<String> messages = warnings.messages();
                        assertEquals(1, messages.size(), messages.toString());
                        assertTrue(
                                messages.get(0).contains("watchtower15-logback"),
                                messages.toString());
                    });
        }
    }
}
