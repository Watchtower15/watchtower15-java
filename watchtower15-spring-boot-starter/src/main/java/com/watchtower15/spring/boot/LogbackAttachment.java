package com.watchtower15.spring.boot;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.filter.ThresholdFilter;
import com.watchtower15.logback.WatchTower15Appender;
import com.watchtower15.logs.LogShipper;
import org.jspecify.annotations.Nullable;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;

/** The Logback side of {@link LogAppenderAttacher}: loaded only when Logback is the system. */
final class LogbackAttachment {
    private LogbackAttachment() {}

    static @Nullable Runnable attach(LogShipper shipper, @Nullable String level) {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext logback)) {
            return null;
        }
        Logger root = logback.getLogger(Logger.ROOT_LOGGER_NAME);
        if (root.getAppender(LogAppenderAttacher.NAME) != null) {
            return null;
        }
        WatchTower15Appender appender = new WatchTower15Appender();
        appender.setContext(logback);
        appender.setName(LogAppenderAttacher.NAME);
        appender.setLogShipper(shipper);
        if (level != null && !level.isBlank()) {
            ThresholdFilter filter = new ThresholdFilter();
            filter.setContext(logback);
            filter.setLevel(Level.toLevel(Levels.framework(level), Level.TRACE).toString());
            filter.start();
            appender.addFilter(filter);
        }
        appender.start();
        if (!appender.isStarted()) {
            return null;
        }
        root.addAppender(appender);
        return () -> {
            root.detachAppender(appender);
            appender.stop();
        };
    }
}
