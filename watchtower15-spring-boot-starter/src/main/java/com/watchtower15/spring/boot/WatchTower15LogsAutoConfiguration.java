package com.watchtower15.spring.boot;

import com.watchtower15.logs.LogShipper;
import com.watchtower15.testing.FakeClient;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;

/**
 * The log pipe: one {@link LogShipper} on the logs client, and the appender of the logging system
 * Spring Boot chose, attached to the root logger once the context is refreshed.
 */
@AutoConfiguration(afterName = "com.watchtower15.spring.boot.WatchTower15AutoConfiguration")
@Conditional(LogsPipeCondition.class)
public class WatchTower15LogsAutoConfiguration {
    /** Creates the auto-configuration. */
    public WatchTower15LogsAutoConfiguration() {}

    /**
     * The shipper the appenders offer to, null when the logs token is malformed (already warned
     * about).
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(LogShipper.class)
    public @Nullable LogShipper watchTower15LogShipper(
            WatchTower15Properties properties,
            WatchTower15Clients clients,
            org.springframework.core.env.Environment environment,
            ObjectProvider<FakeClient> fake) {
        com.watchtower15.WatchTower15Client logs =
                properties.isFake() && fake.getIfAvailable() != null
                        ? fake.getIfAvailable()
                        : clients.logs();
        if (logs == null) {
            return null;
        }
        WatchTower15Properties.Logs options = properties.getLogs();
        LogShipper.Builder builder = LogShipper.builder(logs).shutdownHook(false);
        String stream = options.getStream();
        builder.stream(
                stream != null ? stream : WatchTower15Clients.applicationStream(environment));
        if (options.getQueueCapacity() != null) {
            builder.queueCapacity(options.getQueueCapacity());
        }
        Duration interval = options.getFlushInterval();
        if (interval != null) {
            builder.flushInterval(interval);
        }
        return builder.build();
    }

    /** Attaches the appender when the context is refreshed, and detaches it when it closes. */
    @Bean
    public LogAppenderAttacher watchTower15LogAppenderAttacher(
            ApplicationContext context,
            ObjectProvider<LogShipper> shipper,
            WatchTower15Properties properties) {
        return new LogAppenderAttacher(context, shipper.getIfAvailable(), properties);
    }
}
