package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.context.properties.ConfigurationPropertiesReportEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.endpoint.EndpointAutoConfiguration;
import org.springframework.boot.actuate.context.properties.ConfigurationPropertiesReportEndpoint;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** SB4 and SB5: the configuration metadata with its hints, and the masked credentials. */
class MetadataTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final List<String> PROPERTIES =
            List.of(
                    "api-key",
                    "metrics-token",
                    "logs-token",
                    "api-url",
                    "ingest-url",
                    "timeout",
                    "connect-timeout",
                    "max-retries",
                    "app-info",
                    "fake",
                    "metrics.enabled",
                    "metrics.keys",
                    "metrics.heartbeat",
                    "metrics.max-buckets",
                    "metrics.max-requests",
                    "logs.enabled",
                    "logs.level",
                    "logs.stream",
                    "logs.queue-capacity",
                    "logs.flush-interval",
                    "micrometer.enabled",
                    "micrometer.meters");

    private static JsonObject metadata() throws IOException {
        try (InputStream in =
                MetadataTest.class
                        .getClassLoader()
                        .getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertNotNull(in, "the processor wrote its metadata");
            return JsonValue.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .asObject();
        }
    }

    @Test
    void sb4EveryPropertyIsInTheMetadataWithADescriptionAndTheHintsAreThere() throws IOException {
        JsonObject metadata = metadata();
        Map<String, String> described = new HashMap<>();
        for (JsonValue v : metadata.get("properties").asArray().items()) {
            JsonObject property = v.asObject();
            described.put(
                    property.get("name").asString(),
                    property.has("description") ? property.get("description").asString() : "");
        }
        for (String name : PROPERTIES) {
            String full = "watchtower15." + name;
            assertTrue(described.containsKey(full), full + " is in the metadata");
            assertFalse(described.get(full).isBlank(), full + " has a description");
        }
        Map<String, Set<String>> hints = new HashMap<>();
        for (JsonValue v : metadata.get("hints").asArray().items()) {
            JsonObject hint = v.asObject();
            Set<String> values = new HashSet<>();
            for (JsonValue value : hint.get("values").asArray().items()) {
                values.add(value.asObject().get("value").asString());
            }
            hints.put(hint.get("name").asString(), values);
        }
        assertEquals(Set.of("count", "level"), hints.get("watchtower15.metrics.keys.values"));
        assertTrue(
                java.util.Objects.requireNonNull(hints.get("watchtower15.logs.level"))
                        .contains("warning"));
        assertEquals(
                Set.of("count", "sum", "mean", "max", "active", "duration"),
                hints.get("watchtower15.micrometer.meters[].statistics"));
    }

    @Test
    void sb5TheThreeCredentialsAreMaskedWhereValuesAreShown() {
        String apiKey = "wt15ak_" + HEX + "000000";
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                EndpointAutoConfiguration.class,
                                ConfigurationPropertiesReportEndpointAutoConfiguration.class,
                                WatchTower15AutoConfiguration.class,
                                WatchTower15SanitizingAutoConfiguration.class))
                .withPropertyValues(
                        "management.endpoint.configprops.show-values=ALWAYS",
                        "management.endpoints.web.exposure.include=configprops",
                        "watchtower15.api-key=" + apiKey,
                        "watchtower15.metrics-token=wt15ms_" + HEX,
                        "watchtower15.logs-token=wt15ls_" + HEX,
                        "watchtower15.app-info=acme/1.0")
                .run(context -> {
                    ConfigurationPropertiesReportEndpoint endpoint =
                            context.getBean(ConfigurationPropertiesReportEndpoint.class);
                    Object properties = describedProperties(endpoint);
                    String shown = String.valueOf(properties);
                    assertFalse(shown.contains(HEX), shown);
                    assertFalse(shown.contains("wt15ak_"), shown);
                    assertTrue(shown.contains("acme/1.0"), shown);
                    assertTrue(shown.contains("******"), shown);
                });
    }

    private static Object describedProperties(ConfigurationPropertiesReportEndpoint endpoint) {
        var descriptor = endpoint.configurationProperties();
        for (var context : descriptor.getContexts().values()) {
            for (var entry : context.getBeans().entrySet()) {
                if (entry.getKey().contains("watchtower15")) {
                    return entry.getValue().getProperties();
                }
            }
        }
        return "no watchtower15 bean";
    }
}
