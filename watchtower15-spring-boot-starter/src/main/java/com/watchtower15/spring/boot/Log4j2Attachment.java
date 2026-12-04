package com.watchtower15.spring.boot;

import com.watchtower15.log4j2.WatchTower15Appender;
import com.watchtower15.logs.LogShipper;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.filter.ThresholdFilter;
import org.jspecify.annotations.Nullable;

/** The Log4j2 side of {@link LogAppenderAttacher}: loaded only when Log4j2 is the system. */
final class Log4j2Attachment {
    private Log4j2Attachment() {}

    static @Nullable Runnable attach(
            LogShipper shipper, @Nullable String level, @Nullable ClassLoader loader) {
        org.apache.logging.log4j.spi.LoggerContext found =
                LogManager.getContext(
                        loader != null ? loader : Log4j2Attachment.class.getClassLoader(), false);
        if (!(found instanceof LoggerContext log4j)) {
            return null;
        }
        Configuration config = log4j.getConfiguration();
        if (config.getAppender(LogAppenderAttacher.NAME) != null) {
            return null;
        }
        WatchTower15Appender.Builder builder =
                WatchTower15Appender.newBuilder()
                        .setName(LogAppenderAttacher.NAME)
                        .setLogShipper(shipper);
        if (level != null && !level.isBlank()) {
            builder.setFilter(
                    ThresholdFilter.createFilter(
                            Level.toLevel(Levels.framework(level), Level.TRACE),
                            Filter.Result.ACCEPT,
                            Filter.Result.DENY));
        }
        WatchTower15Appender appender = builder.build();
        if (appender == null) {
            return null;
        }
        appender.start();
        config.addAppender(appender);
        config.getRootLogger().addAppender(appender, null, null);
        log4j.updateLoggers();
        return () -> {
            config.getRootLogger().removeAppender(LogAppenderAttacher.NAME);
            config.getAppenders().remove(LogAppenderAttacher.NAME);
            appender.stop();
            log4j.updateLoggers();
        };
    }
}
