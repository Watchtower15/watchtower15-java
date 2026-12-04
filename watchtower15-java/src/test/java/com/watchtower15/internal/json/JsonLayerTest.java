package com.watchtower15.internal.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.api.models.ServersSecurityFindingsItemVulnerabilityLocation;
import com.watchtower15.api.models.ServersSecurityFindingsItemVulnerabilityLocationKind;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.internal.generated.ServersSecurityFindingsItemVulnerabilityLocationCodec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * J11 and J12: unknown fields and enum values are kept; the SDK's own bounds hold whatever an
 * application sets.
 */
class JsonLayerTest {
    /**
     * The process-wide override exists from jackson-core 2.15.1; the lowest set pins 2.15.0, where
     * there is nothing to loosen.
     */
    private static void override(StreamReadConstraints constraints) {
        try {
            StreamReadConstraints.class
                    .getMethod("overrideDefaultStreamReadConstraints", StreamReadConstraints.class)
                    .invoke(null, constraints);
        } catch (ReflectiveOperationException e) {
            // not present in this version of jackson-core
        }
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void j11_an_unknown_field_and_an_unknown_enum_value_are_kept() {
        ServersSecurityFindingsItemVulnerabilityLocation m =
                Json.read(
                        ServersSecurityFindingsItemVulnerabilityLocationCodec.INSTANCE,
                        bytes(
                                "{\"container_uuid\":\"c1\",\"image_ref\":\"nginx:1\",\"kind\":\"from-the-future\",\"extra\":{\"a\":[1,2.50,null,true]}}"));
        assertEquals("c1", m.containerUuid().orElseThrow());
        assertEquals("from-the-future", m.kind().value());
        assertEquals(
                ServersSecurityFindingsItemVulnerabilityLocationKind.Known._UNKNOWN,
                m.kind().known());
        assertEquals(1, m.additionalProperties().size());
        assertEquals(
                "{\"a\":[1,2.50,null,true]}", m.additionalProperties().get("extra").toJsonString());
        JsonObject written = m.toJson();
        assertEquals("from-the-future", written.get("kind").asString());
        assertEquals(m.additionalProperties().get("extra"), written.get("extra"));
        ServersSecurityFindingsItemVulnerabilityLocation again =
                m.toBuilder().imageRef("redis:7").build();
        assertEquals("redis:7", again.imageRef().orElseThrow());
        assertEquals(m.additionalProperties(), again.additionalProperties());
    }

    @Test
    void j11_a_missing_required_field_is_left_unset_in_an_answer_and_refused_in_a_build() {
        // An answer may omit what the server does not send: what it did send stays usable.
        assertEquals(
                "c1",
                Json.read(
                                ServersSecurityFindingsItemVulnerabilityLocationCodec.INSTANCE,
                                bytes("{\"container_uuid\":\"c1\"}"))
                        .toJson()
                        .get("container_uuid")
                        .asString());
        // A caller's build still names what it left out.
        assertThrows(
                com.watchtower15.errors.ConfigurationException.class,
                () ->
                        com.watchtower15.api.models.ServersSecurityFindingsItemVulnerabilityLocation
                                .builder()
                                .build());
        // A wrong type is still refused.
        assertThrows(
                UnexpectedResponseException.class,
                () ->
                        Json.read(
                                ServersSecurityFindingsItemVulnerabilityLocationCodec.INSTANCE,
                                bytes(
                                        "{\"container_uuid\":1,\"image_ref\":\"i\",\"kind\":\"k\"}")));
        assertThrows(
                UnexpectedResponseException.class,
                () -> Json.read(Codecs.STRING, bytes("\"a\" \"b\"")));
        assertThrows(
                UnexpectedResponseException.class,
                () -> Json.read(Codecs.STRING, bytes("{\"a\":")));
    }

    @Test
    void j12_the_sdk_s_own_bounds_hold_even_after_an_application_loosens_the_defaults() {
        StreamReadConstraints loose =
                StreamReadConstraints.builder()
                        .maxStringLength(Integer.MAX_VALUE)
                        .maxNestingDepth(Integer.MAX_VALUE)
                        .maxNumberLength(Integer.MAX_VALUE)
                        .build();
        override(loose);
        try {
            String bigString = "\"" + "a".repeat(21_000_000) + "\"";
            assertThrows(
                    UnexpectedResponseException.class,
                    () -> Json.read(Codecs.STRING, bytes(bigString)));
            String deep = "[".repeat(2_000) + "]".repeat(2_000);
            assertThrows(
                    UnexpectedResponseException.class,
                    () -> Json.read(Codecs.JSON_VALUE, bytes(deep)));
            String number = "1" + "0".repeat(2_000);
            assertThrows(
                    UnexpectedResponseException.class,
                    () -> Json.read(Codecs.JSON_VALUE, bytes(number)));
            assertEquals("ok", Json.read(Codecs.STRING, bytes("\"ok\"")));
            assertTrue(
                    Json.read(Codecs.JSON_VALUE, bytes("[".repeat(900) + "]".repeat(900)))
                            .isArray());
        } finally {
            override(StreamReadConstraints.defaults());
        }
    }

    @Test
    void json_values_round_trip_and_codecs_cover_the_scalars() {
        JsonValue parsed = JsonValue.parse("{\"b\":[1,\"x\",{\"c\":null}],\"a\":1.50}");
        assertEquals("{\"b\":[1,\"x\",{\"c\":null}],\"a\":1.50}", parsed.toJsonString());
        assertEquals(1, parsed.asObject().get("b").asArray().items().get(0).asLong());
        assertEquals(
                List.of("a", "b"),
                Json.read(Codecs.list(Codecs.STRING), bytes("[\"a\",null,\"b\"]")));
        assertEquals(Map.of("k", 5L), Json.read(Codecs.map(Codecs.LONG), bytes("{\"k\":5}")));
        assertEquals(
                java.time.Instant.ofEpochMilli(1700000000123L),
                Json.read(Codecs.INSTANT, bytes("1700000000123")));
        assertEquals(
                java.time.LocalDate.of(2026, 12, 4),
                Json.read(Codecs.DATE, bytes("\"2026-12-04\"")));
        assertThrows(
                UnexpectedResponseException.class,
                () -> Json.read(Codecs.DATE, bytes("\"4 Dec\"")));
        assertThrows(
                com.watchtower15.errors.ConfigurationException.class, () -> JsonValue.parse("{"));
        assertThrows(
                com.watchtower15.errors.ConfigurationException.class,
                () -> JsonValue.of(Double.NaN));
    }
}
