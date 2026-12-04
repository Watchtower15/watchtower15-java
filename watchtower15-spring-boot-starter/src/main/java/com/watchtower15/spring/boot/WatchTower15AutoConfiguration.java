package com.watchtower15.spring.boot;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.JdkHttpTransport;
import com.watchtower15.metrics.Aggregator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;

/**
 * The client and the aggregator: each pipe has a client of its own holding only its credential, all
 * sending through one transport, and nothing here fails an application's start.
 */
@AutoConfiguration
@EnableConfigurationProperties(WatchTower15Properties.class)
public class WatchTower15AutoConfiguration {
    private static final Log LOG = LogFactory.getLog(WatchTower15AutoConfiguration.class);

    /** Creates the auto-configuration. */
    public WatchTower15AutoConfiguration() {}

    /**
     * The transport the three clients send through: the application's own bean when there is one,
     * else one on the JVM's default trust.
     */
    @Bean
    @ConditionalOnMissingBean(HttpTransport.class)
    public JdkHttpTransport watchTower15HttpTransport() {
        return new JdkHttpTransport();
    }

    @Bean(destroyMethod = "close")
    WatchTower15Clients watchTower15Clients(
            WatchTower15Properties properties, Environment environment, HttpTransport transport) {
        return new WatchTower15Clients(properties, environment, transport);
    }

    /** The API client: it holds the API key only. */
    @Bean(destroyMethod = "")
    @ConditionalOnMissingBean(WatchTower15Client.class)
    public WatchTower15Client watchTower15Client(WatchTower15Clients clients) {
        return clients.api();
    }

    /**
     * The aggregator, built when a metrics token is set and the metrics are not disabled. A token
     * that is malformed gives an aggregator that records nothing, so an application that takes an
     * <code>Aggregator</code> still starts.
     */
    @Bean
    @ConditionalOnMissingBean(Aggregator.class)
    @Conditional(MetricsPipeCondition.class)
    public Aggregator watchTower15Aggregator(
            WatchTower15Properties properties, WatchTower15Clients clients) {
        WatchTower15Client metrics = clients.metrics();
        if (metrics == null) {
            return Aggregator.builder(clients.api()).enabled(false).build();
        }
        WatchTower15Properties.Metrics options = properties.getMetrics();
        Aggregator.Builder builder = Aggregator.builder(metrics);
        if (!options.getKeys().isEmpty()) {
            Map<String, MetricType> allowed = new LinkedHashMap<>();
            for (Map.Entry<String, String> key : options.getKeys().entrySet()) {
                if (WatchTower15Clients.isCountOrLevel(key.getValue())) {
                    allowed.put(key.getKey(), MetricType.of(key.getValue()));
                } else {
                    LOG.warn(
                            "WatchTower15: watchtower15.metrics.keys."
                                    + key.getKey()
                                    + " must be count or level and is ignored");
                }
            }
            builder.allowList(allowed);
        }
        if (options.getHeartbeat() != null) {
            builder.heartbeat(options.getHeartbeat());
        }
        if (options.getMaxBuckets() != null) {
            builder.maxBuckets(options.getMaxBuckets());
        }
        if (options.getMaxRequests() != null) {
            builder.maxRequests(options.getMaxRequests());
        }
        Aggregator aggregator = builder.build();
        for (String problem : aggregator.configProblems()) {
            LOG.warn("WatchTower15: watchtower15.metrics: " + problem);
        }
        return aggregator;
    }
}
