package com.watchtower15.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.api.Page;
import com.watchtower15.api.params.AlarmChannelsListParams;
import com.watchtower15.api.params.AlarmChannelsUpdateParams;
import com.watchtower15.api.params.DatabasesUpdateParams;
import com.watchtower15.api.params.DatabasesUpdateParamsStorage;
import com.watchtower15.api.params.LogsSearchParams;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.errors.WatchTower15Exception;
import com.watchtower15.internal.generated.OperationTable;
import com.watchtower15.internal.json.Codecs;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** J18 and J23 to J26's sync cases: the query, the body, the keys, the 204 rule and paging. */
class OperationRunnerTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock();

    private OperationRunner runner() {
        String base62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(HEX.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        long n = crc.getValue();
        StringBuilder sum = new StringBuilder();
        while (n > 0) {
            sum.insert(0, base62.charAt((int) (n % 62)));
            n /= 62;
        }
        while (sum.length() < 6) {
            sum.insert(0, '0');
        }
        return new OperationRunner(
                new ClientConfig(
                        new Credentials("wt15ak_" + HEX + sum, null, null),
                        "https://api.example.test/v1",
                        "https://ingest.example.test",
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(2),
                        2,
                        Duration.ofMinutes(1),
                        "wt15-test",
                        clock,
                        transport));
    }

    private static String items(int... ids) {
        List<String> out = new ArrayList<>();
        for (int id : ids) {
            out.add("{\"id\":" + id + "}");
        }
        return "[" + String.join(",", out) + "]";
    }

    private static List<Long> ids(Page<JsonValue> page) {
        List<Long> out = new ArrayList<>();
        for (JsonValue v : page.data()) {
            out.add(v.asObject().get("id").asLong());
        }
        return out;
    }

    private Page<JsonValue> list(OperationRunner runner, AlarmChannelsListParams params) {
        return runner.page(
                OperationTable.PUBLIC_ALARM_CHANNELS_LIST,
                new String[0],
                params,
                Codecs.JSON_VALUE,
                null);
    }

    @Test
    void j23TheQueryIsSortedByPhpsRule() {
        transport.enqueue(MockTransport.json(200, "{\"data\":[]}"));
        runner().page(
                        OperationTable.PUBLIC_LOGS_SEARCH,
                        new String[0],
                        LogsSearchParams.builder()
                                .search("a b ü")
                                .limit(5L)
                                .include(Arrays.asList("x", null, "y z"))
                                .excludeWords(null)
                                .build(),
                        Codecs.JSON_VALUE,
                        null);
        assertEquals(
                "https://api.example.test/v1/logs?include[]=x&include[]=y%20z&limit=5&search=a%20b%20%C3%BC",
                transport.requests().get(0).url());
    }

    @Test
    void j23ScalarsAreWrittenByTheRule() {
        Query q = new Query();
        q.put("zeta", true);
        q.put("alpha", Instant.parse("2026-01-01T00:00:00.123Z"));
        q.put("mid", 12.5d);
        q.put("whole", 3.0d);
        q.put("gone", null);
        q.put("n", 7L);
        assertEquals("alpha=1767225600123&mid=12.5&n=7&whole=3&zeta=1", q.toString());
        Query space = new Query();
        space.put("q r", "ü ~-_.");
        assertEquals("q%20r=%C3%BC%20~-_.", space.toString());
    }

    @Test
    void j23AnEmptyPathValueIsRefusedNamingTheParameter() {
        ConfigurationException e =
                assertThrows(
                        ConfigurationException.class,
                        () ->
                                runner().send(
                                                OperationTable.PUBLIC_ALARM_CHANNELS_UPDATE,
                                                new String[] {""},
                                                null,
                                                Codecs.JSON_VALUE,
                                                null));
        assertTrue(e.getMessage().contains("channel_uuid"));
        assertTrue(transport.requests().isEmpty());
    }

    @Test
    void j24OnlyWhatWasSetIsSentAndANullIsSentAsNull() {
        transport.enqueue(MockTransport.envelope(200, "{}"), MockTransport.envelope(200, "{}"));
        runner().send(
                        OperationTable.PUBLIC_DATABASES_UPDATE,
                        new String[] {"db1"},
                        DatabasesUpdateParams.builder()
                                .storage(
                                        DatabasesUpdateParamsStorage.builder()
                                                .ceilingGib(null)
                                                .build())
                                .build(),
                        Codecs.JSON_VALUE,
                        null);
        runner().send(
                        OperationTable.PUBLIC_ALARM_CHANNELS_UPDATE,
                        new String[] {"c1"},
                        AlarmChannelsUpdateParams.builder().active(false).build(),
                        Codecs.JSON_VALUE,
                        null);
        assertEquals("{\"storage\":{\"ceiling_gib\":null}}", transport.requests().get(0).body());
        assertEquals("{\"active\":false}", transport.requests().get(1).body());
    }

    @Test
    void j25AWriteWithNothingSetSendsAnEmptyObjectAndEveryWriteIsKeyed() {
        transport.enqueue(MockTransport.envelope(200, "{}"));
        runner().send(
                        OperationTable.PUBLIC_ALARM_CHANNELS_UPDATE,
                        new String[] {"c/1"},
                        null,
                        Codecs.JSON_VALUE,
                        null);
        MockTransport.Recorded sent = transport.requests().get(0);
        assertEquals("{}", sent.body());
        assertEquals("PUT", sent.method());
        assertTrue(sent.url().endsWith("/alarm-channels/c%2F1"));
        assertEquals(36, sent.headers().get("Idempotency-Key").get(0).length());
        assertEquals("application/json", sent.headers().get("Content-Type").get(0));
    }

    @Test
    void j25ARead204OnAnEmptyOperationIsVoidButOnADataOperationIsUnexpected() {
        transport.enqueue(MockTransport.answer(204, Map.of(), ""));
        runner().sendEmpty(
                        OperationTable.PUBLIC_ALARM_CHANNELS_DELETE,
                        new String[] {"c1"},
                        null,
                        null);
        assertEquals(1, transport.requests().size());
        transport.enqueue(MockTransport.answer(204, Map.of(), ""));
        assertThrows(
                UnexpectedResponseException.class,
                () ->
                        runner().send(
                                        OperationTable.PUBLIC_ALARM_CHANNELS_UPDATE,
                                        new String[] {"c1"},
                                        null,
                                        Codecs.JSON_VALUE,
                                        null));
    }

    @Test
    void j26APageListAnswersItsFieldsAndIsFollowedByPage() {
        transport.enqueue(
                MockTransport.json(
                        200,
                        "{\"data\":"
                                + items(1, 2)
                                + ",\"current_page\":1,\"per_page\":2,\"last_page\":3,\"total\":5,\"meta\":{\"a\":1}}"),
                MockTransport.json(
                        200,
                        "{\"data\":"
                                + items(3, 4)
                                + ",\"current_page\":2,\"per_page\":2,\"last_page\":3,\"total\":5}"));
        OperationRunner runner = runner();
        Page<JsonValue> first = list(runner, AlarmChannelsListParams.builder().limit(2L).build());
        assertEquals(List.of(1L, 2L), ids(first));
        assertEquals(1, first.currentPage().getAsLong());
        assertEquals(2, first.perPage().getAsLong());
        assertEquals(3, first.lastPage().getAsLong());
        assertEquals(5, first.total().getAsLong());
        assertTrue(first.nextCursor().isEmpty());
        assertTrue(first.meta().isPresent());
        assertTrue(first.hasNextPage());
        Page<JsonValue> second = first.nextPage();
        assertEquals(List.of(3L, 4L), ids(second));
        String next = transport.requests().get(1).url();
        assertTrue(next.contains("page=2"), next);
        assertTrue(next.contains("limit=2"), next);
        assertFalse(next.contains("cursor"), next);
    }

    @Test
    void j26ATimeListIsFollowedByCursorAndTheLastPageHasNoNext() {
        transport.enqueue(
                MockTransport.json(200, "{\"data\":" + items(1) + ",\"next_cursor\":\"c2\"}"),
                MockTransport.json(200, "{\"data\":" + items(2) + ",\"next_cursor\":null}"));
        OperationRunner runner = runner();
        Page<JsonValue> first =
                runner.page(
                        OperationTable.PUBLIC_LOGS_SEARCH,
                        new String[0],
                        LogsSearchParams.builder().search("x").build(),
                        Codecs.JSON_VALUE,
                        null);
        assertEquals("c2", first.nextCursor().orElseThrow());
        assertTrue(first.currentPage().isEmpty());
        assertTrue(first.hasNextPage());
        Page<JsonValue> last = first.nextPage();
        String next = transport.requests().get(1).url();
        assertTrue(next.contains("cursor=c2"), next);
        assertTrue(next.contains("search=x"), next);
        assertFalse(next.contains("page="), next);
        assertFalse(last.hasNextPage());
        assertThrows(WatchTower15Exception.class, last::nextPage);
        assertEquals(2, transport.requests().size());
    }

    @Test
    void j26AnEmptyPageListHasNoNextPageAndAutoPagerEndsAtOnce() {
        transport.enqueue(
                MockTransport.json(
                        200,
                        "{\"data\":[],\"current_page\":1,\"per_page\":2,\"last_page\":1,\"total\":0}"));
        Page<JsonValue> page = list(runner(), null);
        assertFalse(page.hasNextPage());
        assertFalse(page.autoPager().iterator().hasNext());
        assertEquals(1, transport.requests().size());
    }

    private static com.watchtower15.http.TransportResponse paged(
            int current, int last, int id, long remaining, Instant reset) {
        return MockTransport.answer(
                200,
                Map.of(
                        "content-type", List.of("application/json"),
                        "x-ratelimit-limit", List.of("60"),
                        "x-ratelimit-remaining", List.of(Long.toString(remaining)),
                        "x-ratelimit-reset", List.of(Long.toString(reset.getEpochSecond()))),
                "{\"data\":"
                        + items(id)
                        + ",\"current_page\":"
                        + current
                        + ",\"per_page\":1,\"last_page\":"
                        + last
                        + "}");
    }

    @Test
    void j18AutoPagerWaitsForAResetThirtySecondsAway() {
        Instant reset = clock.now().plusSeconds(30);
        transport.enqueue(
                paged(1, 3, 1, 0, reset), paged(2, 3, 2, 5, reset), paged(3, 3, 3, 5, reset));
        List<Long> seen = new ArrayList<>();
        for (JsonValue v : list(runner(), null).autoPager()) {
            seen.add(v.asObject().get("id").asLong());
        }
        assertEquals(List.of(1L, 2L, 3L), seen);
        assertEquals(List.of(Duration.ofSeconds(30)), clock.waits());
    }

    @Test
    void j18AResetNinetySecondsAwayThrowsWithoutSendingTheNextRequest() {
        Instant reset = clock.now().plusSeconds(90);
        transport.enqueue(paged(1, 3, 1, 0, reset));
        Page<JsonValue> first = list(runner(), null);
        RateLimitException e = assertThrows(RateLimitException.class, first::nextPage);
        assertEquals(Duration.ofSeconds(90), e.retryAfter().orElseThrow());
        assertEquals(1, transport.requests().size());
        assertTrue(clock.waits().isEmpty());
    }

    @Test
    void j18AutoPagerStreamsLazily() {
        transport.enqueue(paged(1, 2, 1, 5, clock.now()), paged(2, 2, 2, 5, clock.now()));
        Page<JsonValue> first = list(runner(), null);
        assertEquals(1, transport.requests().size());
        assertEquals(2, first.autoPager().stream().count());
        assertEquals(2, transport.requests().size());
    }
}
