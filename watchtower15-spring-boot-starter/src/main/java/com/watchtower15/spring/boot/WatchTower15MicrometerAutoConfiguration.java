package com.watchtower15.spring.boot;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.micrometer.MeterSelection;
import com.watchtower15.micrometer.MeterStatistic;
import com.watchtower15.micrometer.WatchTower15MeterRegistry;
import com.watchtower15.testing.FakeClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.ConditionalOnEnabledMetricsExport;
import org.springframework.context.annotation.Bean;

/**
 * The Micrometer registry, built when <code>watchtower15.micrometer.meters</code> is not empty. It
 * is ordered and conditioned as Boot's own export configurations are, so <code>
 * management.defaults.metrics.export.enabled=false</code> and <code>
 * management.watchtower15.metrics.export.enabled=false</code> turn it off.
 */
@AutoConfiguration(
        beforeName =
                "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration",
        afterName = {
            "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration",
            "com.watchtower15.spring.boot.WatchTower15AutoConfiguration"
        })
@ConditionalOnClass({MeterRegistry.class, WatchTower15MeterRegistry.class})
@ConditionalOnEnabledMetricsExport("watchtower15")
public class WatchTower15MicrometerAutoConfiguration {
    private static final Log LOG = LogFactory.getLog(WatchTower15MicrometerAutoConfiguration.class);

    /** Creates the auto-configuration. */
    public WatchTower15MicrometerAutoConfiguration() {}

    /**
     * The registry; no bean when no meter is selected, the micrometer pipe is off, or the metrics
     * token is not usable. A key the aggregator already counts is never also selected.
     */
    @Bean
    @ConditionalOnMissingBean(WatchTower15MeterRegistry.class)
    public @Nullable WatchTower15MeterRegistry watchTower15MeterRegistry(
            WatchTower15Properties properties,
            WatchTower15Clients clients,
            ObjectProvider<FakeClient> fake) {
        WatchTower15Properties.Micrometer options = properties.getMicrometer();
        if (!options.isEnabled() || options.getMeters().isEmpty()) {
            return null;
        }
        WatchTower15Client metrics =
                properties.isFake() && fake.getIfAvailable() != null
                        ? fake.getIfAvailable()
                        : clients.metrics();
        if (metrics == null) {
            LOG.warn(
                    "WatchTower15: watchtower15.micrometer.meters is set but there is no usable"
                            + " metrics token, so no registry is built");
            return null;
        }
        WatchTower15MeterRegistry.Builder builder =
                WatchTower15MeterRegistry.builder(metrics)
                        .reservedKeys(properties.getMetrics().getKeys().keySet());
        for (WatchTower15Properties.Meter meter : options.getMeters()) {
            String name = meter.getName();
            if (name == null || name.isBlank()) {
                LOG.warn("WatchTower15: a watchtower15.micrometer.meters entry has no name");
                continue;
            }
            MeterSelection selection = MeterSelection.named(name).tags(meter.getTags());
            if (meter.getKey() != null && !meter.getKey().isBlank()) {
                selection = selection.key(meter.getKey());
            }
            List<MeterStatistic> statistics = new ArrayList<>();
            for (String text : meter.getStatistics()) {
                MeterStatistic statistic = statistic(text);
                if (statistic == null) {
                    LOG.warn(
                            "WatchTower15: watchtower15.micrometer.meters statistic '"
                                    + text
                                    + "' of '"
                                    + name
                                    + "' is unknown and ignored");
                } else {
                    statistics.add(statistic);
                }
            }
            builder.meter(selection.statistics(statistics.toArray(new MeterStatistic[0])));
        }
        WatchTower15MeterRegistry registry = builder.build();
        for (String problem : registry.configProblems()) {
            LOG.warn("WatchTower15: watchtower15.micrometer: " + problem);
        }
        return registry;
    }

    private static @Nullable MeterStatistic statistic(String text) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        for (MeterStatistic statistic : MeterStatistic.values()) {
            if (statistic.suffix().equals(wanted)) {
                return statistic;
            }
        }
        return null;
    }
}
