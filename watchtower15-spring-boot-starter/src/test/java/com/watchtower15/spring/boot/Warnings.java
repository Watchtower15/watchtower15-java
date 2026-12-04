package com.watchtower15.spring.boot;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

/**
 * Collects the WARN records the starter writes. Spring's commons-logging reaches Log4j2 when
 * log4j-core is on the class path, whose default configuration drops a WARN, so the root is lowered
 * while a test runs.
 */
final class Warnings implements AutoCloseable {
    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final LoggerContext context;
    private final LoggerConfig root;
    private final Level before;
    private final AbstractAppender appender;

    private Warnings() {
        context = (LoggerContext) LogManager.getContext(false);
        Configuration config = context.getConfiguration();
        root = config.getRootLogger();
        before = root.getLevel();
        appender =
                new AbstractAppender("wt15-test-warnings", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                            messages.add(event.getMessage().getFormattedMessage());
                        }
                    }
                };
        appender.start();
        config.addAppender(appender);
        root.setLevel(Level.WARN);
        root.addAppender(appender, Level.WARN, null);
        context.updateLoggers();
    }

    static Warnings capture() {
        return new Warnings();
    }

    List<String> messages() {
        return messages;
    }

    @Override
    public void close() {
        root.removeAppender(appender.getName());
        context.getConfiguration().getAppenders().remove(appender.getName());
        root.setLevel(before);
        appender.stop();
        context.updateLoggers();
    }
}
