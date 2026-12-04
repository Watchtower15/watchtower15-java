package com.watchtower15.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.logs.LogFlushReport;
import com.watchtower15.logs.LogShipper;
import java.time.Duration;
import java.util.List;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.DefaultConfiguration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.junit.jupiter.api.Test;

/** V13: a line through each appender, each in a logging context of its own. */
class AppendersLiveTest {
    private static final String RUN = Live.run();

    private static LogShipper shipper(WatchTower15Client c) {
        return LogShipper.builder(c).stream(Live.STREAM)
                .manualFlush(true)
                .shutdownHook(false)
                .build();
    }

    @Test
    void v13ALineThroughEachAppenderIsFoundByLogSearch() {
        WatchTower15Client c = Live.client();
        String logback = "sdk-it-java " + RUN + " via logback";
        String log4j = "sdk-it-java " + RUN + " via log4j2";

        LogShipper first = shipper(c);
        LoggerContext context = new LoggerContext();
        context.setName("v13-logback");
        context.start();
        com.watchtower15.logback.WatchTower15Appender appender =
                new com.watchtower15.logback.WatchTower15Appender();
        appender.setContext(context);
        appender.setName("wt15");
        appender.setLogShipper(first);
        appender.start();
        ch.qos.logback.classic.Logger logger = context.getLogger("v13.logback");
        logger.setAdditive(false);
        logger.setLevel(Level.INFO);
        logger.addAppender(appender);
        logger.error(logback);
        appender.stop();
        LogFlushReport r1 = first.close(Duration.ofSeconds(10));
        assertEquals(1L, r1.linesSent(), r1.toString());
        context.stop();

        LogShipper second = shipper(c);
        org.apache.logging.log4j.core.LoggerContext lc =
                new org.apache.logging.log4j.core.LoggerContext("v13-log4j2");
        Configuration config = new DefaultConfiguration();
        lc.start(config);
        com.watchtower15.log4j2.WatchTower15Appender app =
                com.watchtower15.log4j2.WatchTower15Appender.newBuilder()
                        .setName("wt15")
                        .setLogShipper(second)
                        .build();
        assertNotNull(app);
        app.start();
        config.addAppender(app);
        LoggerConfig lcfg =
                new LoggerConfig("v13.log4j2", org.apache.logging.log4j.Level.INFO, false);
        lcfg.addAppender(app, null, null);
        config.addLogger("v13.log4j2", lcfg);
        lc.updateLoggers();
        lc.getLogger("v13.log4j2").warn(log4j);
        app.stop(10, java.util.concurrent.TimeUnit.SECONDS);
        LogFlushReport r2 = second.close(Duration.ofSeconds(10));
        assertEquals(1L, r2.linesSent(), r2.toString());
        lc.stop();

        List<String> found =
                Live.until(
                        () -> LiveSuiteTest.searchLogs(c, RUN + " via"),
                        m ->
                                LiveSuiteTest.count(m, "via logback") > 0
                                        && LiveSuiteTest.count(m, "via log4j2") > 0);
        assertTrue(
                found.stream()
                        .anyMatch(m ->
                                m.contains("via logback") && m.contains("error/" + Live.STREAM)),
                found.toString());
        assertTrue(
                found.stream()
                        .anyMatch(m ->
                                m.contains("via log4j2") && m.contains("warning/" + Live.STREAM)),
                found.toString());
    }
}
