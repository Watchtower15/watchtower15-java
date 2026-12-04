package com.watchtower15.spring.boot;

import com.watchtower15.logs.LogShipper;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.util.ClassUtils;

/**
 * Attaches the appender of the logging system Spring Boot chose, never one picked by the class
 * path: Boot takes Logback whenever its classes load, so both appender classes can load in a
 * Logback application.
 */
public final class LogAppenderAttacher
        implements ApplicationListener<ContextRefreshedEvent>, DisposableBean {
    private static final Log LOG = LogFactory.getLog(LogAppenderAttacher.class);
    static final String NAME = "WatchTower15";
    private static final String LOGBACK_SYSTEM =
            "org.springframework.boot.logging.logback.LogbackLoggingSystem";
    private static final String LOG4J2_SYSTEM =
            "org.springframework.boot.logging.log4j2.Log4J2LoggingSystem";

    private final ApplicationContext context;
    private final @Nullable LogShipper shipper;
    private final @Nullable String level;
    private @Nullable Runnable detach;
    private boolean done;

    LogAppenderAttacher(
            ApplicationContext context,
            @Nullable LogShipper shipper,
            WatchTower15Properties properties) {
        this.context = context;
        this.shipper = shipper;
        this.level = properties.getLogs().getLevel();
    }

    @Override
    public synchronized void onApplicationEvent(ContextRefreshedEvent event) {
        if (done || !ownContext(event) || shipper == null) {
            return;
        }
        done = true;
        String system = loggingSystem();
        ClassLoader loader = context.getClassLoader();
        try {
            if (LOGBACK_SYSTEM.equals(system)
                    && ClassUtils.isPresent(
                            "com.watchtower15.logback.WatchTower15Appender", loader)) {
                detach = LogbackAttachment.attach(shipper, level);
            } else if (LOG4J2_SYSTEM.equals(system)
                    && ClassUtils.isPresent(
                            "com.watchtower15.log4j2.WatchTower15Appender", loader)) {
                detach = Log4j2Attachment.attach(shipper, level, loader);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("WatchTower15: the log appender was not attached: " + e);
            return;
        }
        if (detach == null) {
            LOG.warn(
                    "WatchTower15: no log appender was attached: the logging system is "
                            + system.substring(system.lastIndexOf('.') + 1)
                            + moduleHint(system, loader)
                            + ", and the logs token is set");
        }
    }

    @SuppressWarnings("ReferenceEquality") // the very context, not an equal one
    private boolean ownContext(ContextRefreshedEvent event) {
        return event.getApplicationContext() == context;
    }

    private static String moduleHint(String system, @Nullable ClassLoader loader) {
        if (LOGBACK_SYSTEM.equals(system)) {
            return ClassUtils.isPresent("com.watchtower15.logback.WatchTower15Appender", loader)
                    ? ""
                    : "; add watchtower15-logback";
        }
        if (LOG4J2_SYSTEM.equals(system)) {
            return ClassUtils.isPresent("com.watchtower15.log4j2.WatchTower15Appender", loader)
                    ? ""
                    : "; add watchtower15-log4j2";
        }
        return "";
    }

    private String loggingSystem() {
        try {
            LoggingSystem system =
                    context.containsBean("springBootLoggingSystem")
                            ? context.getBean("springBootLoggingSystem", LoggingSystem.class)
                            : LoggingSystem.get(
                                    context.getClassLoader() != null
                                            ? context.getClassLoader()
                                            : LogAppenderAttacher.class.getClassLoader());
            return system.getClass().getName();
        } catch (RuntimeException | LinkageError e) {
            return "none";
        }
    }

    @Override
    public synchronized void destroy() {
        Runnable d = detach;
        detach = null;
        if (d != null) {
            d.run();
        }
    }
}
