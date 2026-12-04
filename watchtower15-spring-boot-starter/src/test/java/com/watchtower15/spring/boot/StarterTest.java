package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.WatchTower15Exception;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.JdkHttpTransport;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.testing.FakeClient;
import com.watchtower15.testing.MockTransport;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** SB1 to SB3, SB6 and SB11, and the shared transport. */
class StarterTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String API_KEY = "wt15ak_" + HEX + checksum(HEX);
    private static final String METRICS = "wt15ms_" + HEX;

    /** The API key's six-character base62 checksum of its 64 hex characters. */
    private static String checksum(String hex) {
        String base62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(hex.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        long n = crc.getValue();
        StringBuilder sum = new StringBuilder();
        while (n > 0) {
            sum.insert(0, base62.charAt((int) (n % 62)));
            n /= 62;
        }
        while (sum.length() < 6) {
            sum.insert(0, '0');
        }
        return sum.toString();
    }

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(WatchTower15AutoConfiguration.class))
                    .withPropertyValues(
                            "WT15_API_KEY=",
                            "WT15_METRICS_TOKEN=",
                            "WT15_LOGS_TOKEN=",
                            "WT15_API_URL=",
                            "WT15_INGEST_URL=");

    private static void useQuietly(WatchTower15Client client) {
        try {
            client.me();
        } catch (WatchTower15Exception expected) {
            // The mock's answer is not a real one; the request is what the tests look at.
        }
    }

    @Test
    void sb1NothingSetGivesAClientWhoseCallsNameTheProperty() {
        runner.run(context -> {
            assertFalse(context.getStartupFailure() != null);
            WatchTower15Client client = context.getBean(WatchTower15Client.class);
            ConfigurationException e =
                    assertThrows(ConfigurationException.class, () -> client.servers().list());
            String message = String.valueOf(e.getMessage());
            assertTrue(message.contains("watchtower15.api-key"), message);
            assertThrows(ConfigurationException.class, client::me);
            assertTrue(context.getBeansOfType(Aggregator.class).isEmpty());
        });
    }

    @Test
    void sb2TheApiKeyVariableAloneIsUsed() {
        MockTransport transport = new MockTransport();
        transport.enqueue(MockTransport.json(200, "{\"data\":{}}"));
        runner.withBean(HttpTransport.class, () -> transport)
                .withPropertyValues("WT15_API_KEY=" + API_KEY)
                .run(context -> {
                    useQuietly(context.getBean(WatchTower15Client.class));
                    assertEquals(1, transport.requests().size());
                });
    }

    @Test
    void sb3AMalformedLogsTokenWarnsOnceAndTheAggregatorRuns() {
        List<LogRecord> warnings = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                            warnings.add(record);
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        java.util.logging.Logger logger =
                java.util.logging.Logger.getLogger(WatchTower15Clients.class.getName());
        logger.addHandler(handler);
        try {
            runner.withPropertyValues(
                            "watchtower15.logs-token=wt15ls_not-a-token",
                            "watchtower15.metrics-token=" + METRICS)
                    .run(context -> {
                        assertEquals(null, context.getStartupFailure());
                        Aggregator aggregator = context.getBean(Aggregator.class);
                        assertTrue(aggregator.isEnabled());
                    });
        } finally {
            logger.removeHandler(handler);
        }
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).getMessage().contains("watchtower15.logs-token"));
    }

    @Test
    void sb6AUsersOwnClientBeanIsKept() {
        FakeClient own = new FakeClient();
        runner.withBean(WatchTower15Client.class, () -> own)
                .run(context -> {
                    assertSame(own, context.getBean(WatchTower15Client.class));
                    assertEquals(1, context.getBeansOfType(WatchTower15Client.class).size());
                });
    }

    @Test
    void sb11TheUserAgentNamesSpringBoot() {
        MockTransport transport = new MockTransport();
        transport.enqueue(MockTransport.json(200, "{\"data\":{}}"));
        runner.withBean(HttpTransport.class, () -> transport)
                .withPropertyValues(
                        "watchtower15.api-key=" + API_KEY, "watchtower15.app-info=acme/1.0")
                .run(context -> {
                    useQuietly(context.getBean(WatchTower15Client.class));
                    String agent =
                            java.util.Objects.requireNonNull(
                                            transport.requests().get(0).headers().get("User-Agent"))
                                    .get(0);
                    assertTrue(
                            agent.contains("spring-boot/" + SpringBootVersion.getVersion()), agent);
                    assertTrue(agent.contains("acme/1.0"), agent);
                });
    }

    @Test
    void theStartersTransportIsOneBeanAndAnApplicationsOwnReplacesIt() {
        runner.run(context -> {
            assertEquals(1, context.getBeansOfType(HttpTransport.class).size());
            assertInstanceOf(JdkHttpTransport.class, context.getBean(HttpTransport.class));
        });
        MockTransport own = new MockTransport();
        runner.withBean(HttpTransport.class, () -> own)
                .run(context -> {
                    assertEquals(1, context.getBeansOfType(HttpTransport.class).size());
                    assertSame(own, context.getBean(HttpTransport.class));
                });
    }
}
