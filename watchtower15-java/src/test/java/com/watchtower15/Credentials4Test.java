package com.watchtower15;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.internal.ClientConfig;
import com.watchtower15.internal.UserAgent;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;

/**
 * J1 to J6: the builder's bounds, the environment, the credentials' shapes, the URLs, what never
 * prints and the User-Agent.
 */
class Credentials4Test {
    static final String BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    static final String HEX = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static final String METRICS = "wt15ms_" + HEX;
    static final String LOGS = "wt15ls_" + HEX;

    static String apiKey() {
        CRC32 crc = new CRC32();
        crc.update(HEX.getBytes(StandardCharsets.US_ASCII));
        long n = crc.getValue();
        StringBuilder sum = new StringBuilder();
        while (n > 0) {
            sum.insert(0, BASE62.charAt((int) (n % 62)));
            n /= 62;
        }
        while (sum.length() < 6) {
            sum.insert(0, '0');
        }
        return "wt15ak_" + HEX + sum;
    }

    static WatchTower15Client.Builder valid() {
        return WatchTower15Client.builder().apiKey(apiKey());
    }

    private static void refused(WatchTower15Client.Builder b, String needle) {
        ConfigurationException e = assertThrows(ConfigurationException.class, b::build);
        assertTrue(e.getMessage().contains(needle), e.getMessage());
    }

    @Test
    void j1_bounds_are_refused_naming_each() {
        refused(valid().timeout(Duration.ZERO), "timeout");
        refused(valid().timeout(Duration.ofSeconds(301)), "timeout");
        refused(
                valid().timeout(Duration.ofSeconds(5)).connectTimeout(Duration.ofSeconds(6)),
                "connectTimeout");
        refused(valid().maxRetries(11), "maxRetries");
        refused(valid().maxRetries(-1), "maxRetries");
        valid().timeout(Duration.ofMinutes(5))
                .connectTimeout(Duration.ofMinutes(5))
                .maxRetries(10)
                .build();
    }

    @Test
    void j2_from_env_reads_the_map_alone_and_a_setter_wins() {
        String key = apiKey();
        Map<String, String> env =
                Map.of(
                        "WT15_API_KEY", key,
                        "WT15_METRICS_TOKEN", METRICS,
                        "WT15_LOGS_TOKEN", LOGS,
                        "WT15_API_URL", "https://example.test/v1/",
                        "WT15_INGEST_URL", "http://localhost:48009");
        String text = WatchTower15Client.fromEnv(env).toString();
        assertTrue(text.contains("apiUrl=https://example.test/v1,"), text);
        assertTrue(text.contains("ingestUrl=http://localhost:48009,"), text);
        String later =
                WatchTower15Client.builder()
                        .fromEnv(env)
                        .apiUrl("https://later.test")
                        .build()
                        .toString();
        assertTrue(later.contains("apiUrl=https://later.test,"), later);
        String earlier =
                WatchTower15Client.builder()
                        .apiUrl("https://earlier.test")
                        .fromEnv(env)
                        .build()
                        .toString();
        assertTrue(earlier.contains("apiUrl=https://earlier.test,"), earlier);
        // an environment of its own: the map is read, System.getenv() is not
        assertThrows(
                ConfigurationException.class,
                () -> WatchTower15Client.builder().fromEnv(Map.of("WT15_API_KEY", "nope")).build());
        // fromEnv() reads System.getenv(): with no WT15_* variable the client builds with no
        // credential at all
        WatchTower15Client.fromEnv().close();
    }

    @Test
    void j3_credentials_are_checked_by_shape() {
        refused(
                WatchTower15Client.builder().apiKey(METRICS),
                "belongs in metricsToken (WT15_METRICS_TOKEN)");
        refused(
                WatchTower15Client.builder().apiKey(apiKey().substring(0, 40)),
                "apiKey is not a valid API key");
        String bad = apiKey();
        bad = bad.substring(0, bad.length() - 1) + (bad.endsWith("0") ? "1" : "0");
        refused(WatchTower15Client.builder().apiKey(bad), "apiKey is not a valid API key");
        refused(WatchTower15Client.builder().metricsToken(apiKey()), "belongs in apiKey");
        assertTrue(CredentialFormat.isApiKey(apiKey()));
        assertTrue(CredentialFormat.isMetricsToken(METRICS));
        assertTrue(CredentialFormat.isLogsToken(LOGS));
        assertFalse(CredentialFormat.isLogsToken(METRICS));
        assertEquals("wt15ms_…cdef", CredentialFormat.mask(METRICS));
        assertEquals("…", CredentialFormat.mask("nonsense"));
    }

    @Test
    void j4_urls() {
        refused(valid().apiUrl("http://example.com"), "apiUrl must use https");
        valid().apiUrl("http://localhost:48009").build();
        valid().apiUrl("http://127.0.0.1:1").build();
        valid().apiUrl("http://[::1]:1").build();
        refused(valid().apiUrl("https://user:pw@example.com"), "user-info");
        refused(valid().apiUrl("https://example.com/v1?x=1"), "query");
        refused(valid().apiUrl("https://example.com/v1#f"), "fragment");
        refused(valid().ingestUrl("ftp://example.com"), "ingestUrl must use https");
        refused(valid().apiUrl("not a url"), "apiUrl is not a URL");
    }

    @Test
    void j5_nothing_prints_a_credential() {
        String key = apiKey();
        WatchTower15Client.Builder builder =
                WatchTower15Client.builder().apiKey(key).metricsToken(METRICS).logsToken(LOGS);
        WatchTower15Client client = builder.build();
        String text = client.toString() + client.async().getClass().getName();
        for (String secret : new String[] {key, METRICS, LOGS, HEX}) {
            assertFalse(text.contains(secret), text);
            assertFalse(builder.toString().contains(secret));
        }
        assertTrue(client.toString().contains("wt15ak_…"), client.toString());
        assertFalse(
                java.io.Serializable.class.isAssignableFrom(
                        com.watchtower15.internal.Credentials.class));
        assertFalse(java.io.Serializable.class.isAssignableFrom(ClientConfig.class));
    }

    @Test
    void j6_user_agent() {
        String runtime = "java/" + Runtime.version().feature();
        assertEquals("watchtower15-java/1.0.0 " + runtime, UserAgent.build("1.0.0", null, null));
        assertEquals(
                "watchtower15-java/1.0.0 " + runtime + " spring-boot/4.0.1 shop/2.3",
                UserAgent.build(
                        "1.0.0",
                        UserAgent.framework("spring-boot", "4.0.1"),
                        UserAgent.appInfo("shop/2.3")));
        String dev = UserAgent.build("v1.0.0-SNAPSHOT/with space", null, null);
        assertTrue(dev.startsWith("watchtower15-java/1.0.0-SNAPSHOT-with-space "), dev);
        String longest = UserAgent.build("x".repeat(80), null, null);
        assertEquals(("watchtower15-java/" + "x".repeat(46) + " " + runtime), longest);
        assertThrows(ConfigurationException.class, () -> UserAgent.framework("Spring Boot", "1"));
        assertThrows(ConfigurationException.class, () -> UserAgent.appInfo("no-slash"));
        assertEquals(
                1,
                UserAgent.build(com.watchtower15.SdkInfo.VERSION, null, null)
                                .split("watchtower15-java/", -1)
                                .length
                        - 1);
    }
}
