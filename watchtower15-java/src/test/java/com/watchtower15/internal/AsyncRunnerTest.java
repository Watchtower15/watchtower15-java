package com.watchtower15.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.RawResponse;
import com.watchtower15.api.AsyncPage;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.NotFoundException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.errors.WatchTower15Exception;
import com.watchtower15.internal.generated.OperationTable;
import com.watchtower15.internal.json.Codecs;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

/** J19 and J26's async twins, and the raw views (D14). */
class AsyncRunnerTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock();

    private OperationRunner runner() {
        return runner(clock, transport);
    }

    private OperationRunner runner(FakeClock clock, MockTransport transport) {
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

    private static com.watchtower15.http.TransportResponse paged(
            int current, int last, int id, long remaining, Instant reset) {
        return MockTransport.answer(
                200,
                Map.of(
                        "content-type", List.of("application/json"),
                        "x-request-id", List.of("req-" + id),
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

    private CompletableFuture<AsyncPage<JsonValue>> list(OperationRunner runner) {
        return runner.pageAsync(
                OperationTable.PUBLIC_ALARM_CHANNELS_LIST,
                new String[0],
                null,
                Codecs.JSON_VALUE,
                null);
    }

    @Test
    void j19AnAsyncReadRetriesAndNoThreadSleeps() {
        transport
                .enqueueFailure(new ApiConnectionException("reset", null, true, false, false))
                .enqueue(MockTransport.json(502, "{}"))
                .enqueue(MockTransport.envelope(200, "{\"id\":7}"));
        JsonValue v =
                runner().sendAsync(
                                OperationTable.PUBLIC_ALARM_CHANNELS_VIEW,
                                new String[] {"c1"},
                                null,
                                Codecs.JSON_VALUE,
                                null)
                        .join();
        assertEquals(7, v.asObject().get("id").asLong());
        assertEquals(2, clock.waits().size());
    }

    @Test
    void j19AnAsyncFailureArrivesAsTheTypedExceptionInTheFuture() {
        transport.enqueue(
                MockTransport.problem(
                        404, "{\"status\":404,\"code\":\"not_found\",\"detail\":\"gone\"}"));
        CompletionException e =
                assertThrows(
                        CompletionException.class,
                        () ->
                                runner().sendAsync(
                                                OperationTable.PUBLIC_ALARM_CHANNELS_VIEW,
                                                new String[] {"c1"},
                                                null,
                                                Codecs.JSON_VALUE,
                                                null)
                                        .join());
        assertInstanceOf(NotFoundException.class, e.getCause());
    }

    @Test
    void j19AsyncPagerWaitsThirtySecondsOnTheClockAndThrowsAtNinety() {
        Instant reset = clock.now().plusSeconds(30);
        transport.enqueue(
                paged(1, 3, 1, 0, reset), paged(2, 3, 2, 5, reset), paged(3, 3, 3, 5, reset));
        List<Long> seen = new ArrayList<>();
        list(runner())
                .thenCompose(page ->
                        page.autoPager().forEach(v -> seen.add(v.asObject().get("id").asLong())))
                .join();
        assertEquals(List.of(1L, 2L, 3L), seen);
        assertEquals(List.of(Duration.ofSeconds(30)), clock.waits());

        MockTransport second = new MockTransport();
        Instant far = clock.now().plusSeconds(90);
        second.enqueue(paged(1, 3, 1, 0, far));
        FakeClock clock2 = new FakeClock();
        AsyncPage<JsonValue> first = list(runner(clock2, second)).join();
        CompletionException e =
                assertThrows(CompletionException.class, () -> first.nextPage().join());
        assertInstanceOf(RateLimitException.class, e.getCause());
        assertEquals(1, second.requests().size());
    }

    @Test
    void j26AnAsyncPageListAndTimeListAreFollowedByTheirOwnForm() {
        transport.enqueue(
                MockTransport.json(
                        200,
                        "{\"data\":"
                                + items(1)
                                + ",\"current_page\":1,\"per_page\":1,\"last_page\":2,\"total\":2}"),
                MockTransport.json(
                        200,
                        "{\"data\":"
                                + items(2)
                                + ",\"current_page\":2,\"per_page\":1,\"last_page\":2,\"total\":2}"));
        AsyncPage<JsonValue> first = list(runner()).join();
        assertEquals(2, first.lastPage().getAsLong());
        assertTrue(first.nextCursor().isEmpty());
        AsyncPage<JsonValue> last = first.nextPage().join();
        assertTrue(transport.requests().get(1).url().contains("page=2"));
        assertFalse(last.hasNextPage());
        CompletionException none =
                assertThrows(CompletionException.class, () -> last.nextPage().join());
        assertInstanceOf(WatchTower15Exception.class, none.getCause());
        assertEquals(2, transport.requests().size());

        MockTransport times = new MockTransport();
        times.enqueue(
                MockTransport.json(200, "{\"data\":" + items(1) + ",\"next_cursor\":\"c2\"}"),
                MockTransport.json(200, "{\"data\":" + items(2) + "}"));
        AsyncPage<JsonValue> t1 =
                runner(clock, times)
                        .pageAsync(
                                OperationTable.PUBLIC_LOGS_SEARCH,
                                new String[0],
                                null,
                                Codecs.JSON_VALUE,
                                null)
                        .join();
        assertEquals("c2", t1.nextCursor().orElseThrow());
        t1.nextPage().join();
        String url = times.requests().get(1).url();
        assertTrue(url.contains("cursor=c2"), url);
        assertFalse(url.contains("page="), url);
    }

    @Test
    void theRawViewsCarryTheFactsOfTheAnswer() {
        transport.enqueue(
                MockTransport.answer(
                        200,
                        Map.of(
                                "content-type", List.of("application/json"),
                                "x-request-id", List.of("req-9"),
                                "idempotent-replayed", List.of("true"),
                                "x-ratelimit-limit", List.of("60"),
                                "x-ratelimit-remaining", List.of("59")),
                        "{\"data\":{\"id\":3}}"));
        RawResponse<JsonValue> raw =
                runner().sendRaw(
                                OperationTable.PUBLIC_ALARM_CHANNELS_UPDATE,
                                new String[] {"c1"},
                                null,
                                Codecs.JSON_VALUE,
                                null);
        assertEquals(200, raw.statusCode());
        assertEquals("req-9", raw.requestId().orElseThrow());
        assertTrue(raw.replayed());
        assertEquals(59, raw.rateLimit().orElseThrow().remaining().getAsLong());
        assertEquals("public.alarmChannels.update", raw.operation().orElseThrow());
        assertEquals(3, raw.parse().asObject().get("id").asLong());
        assertEquals(200, raw.info().statusCode());
        assertTrue(raw.headers().containsKey("x-request-id"));

        transport.enqueue(MockTransport.answer(204, Map.of("x-request-id", List.of("req-10")), ""));
        RawResponse<Void> empty =
                runner().sendEmptyRaw(
                                OperationTable.PUBLIC_ALARM_CHANNELS_DELETE,
                                new String[] {"c1"},
                                null,
                                null);
        assertEquals(204, empty.statusCode());
        assertEquals("req-10", empty.requestId().orElseThrow());
        assertNull(empty.parse());
        transport.enqueue(MockTransport.answer(204, Map.of(), ""));
        RawResponse<Void> viaFuture =
                runner().sendEmptyRawAsync(
                                OperationTable.PUBLIC_ALARM_CHANNELS_DELETE,
                                new String[] {"c1"},
                                null,
                                null)
                        .join();
        assertEquals(204, viaFuture.statusCode());
    }
}
