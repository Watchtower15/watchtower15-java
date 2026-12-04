package com.watchtower15.spring.boot;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.testing.FakeAggregator;
import com.watchtower15.testing.FakeClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * <code>watchtower15.fake=true</code>: the client is a {@link FakeClient} and the aggregator a
 * {@link FakeAggregator}, and the log shipper and the registry send into the fake, so a test sends
 * nothing.
 */
@AutoConfiguration(beforeName = "com.watchtower15.spring.boot.WatchTower15AutoConfiguration")
@ConditionalOnProperty(name = "watchtower15.fake", havingValue = "true")
public class WatchTower15FakeAutoConfiguration {
    /** Creates the auto-configuration. */
    public WatchTower15FakeAutoConfiguration() {}

    /** The fake in place of the client. */
    @Bean
    @ConditionalOnMissingBean(WatchTower15Client.class)
    public FakeClient watchTower15FakeClient() {
        return new FakeClient();
    }

    /** The fake in place of the aggregator. */
    @Bean
    @ConditionalOnMissingBean(Aggregator.class)
    public FakeAggregator watchTower15FakeAggregator() {
        return new FakeAggregator();
    }
}
