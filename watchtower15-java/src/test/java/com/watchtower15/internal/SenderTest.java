package com.watchtower15.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.RequestOptions;
import com.watchtower15.SdkClock;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.DailyLimitException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.errors.ServerException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/** J15 to J17, J22, J14's retried edge answer, J5's exception and J19's async twin of J15. */
class SenderTest {
    private static final String HEX =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String METRICS = "wt15ms_" + HEX;

    private static String apiKey() {
        String base62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(HEX.getBytes(StandardCharsets.US_ASCII));
        long n = crc.getValue();
        StringBuilder sum = new StringBuilder();
        while (n > 0) {
            sum.insert(0, base62.charAt((int) (n % 62)));
            n /= 62;
        }
        while (sum.length() < 6) {
            sum.insert(0, '0');
        }
        return "wt15ak_" + HEX + sum;
    }

    private static final class Records implements System.Logger {
        final List<String> lines = new CopyOnWriteArrayList<>();
        final List<Level> levels = new CopyOnWriteArrayList<>();

        @Override
        public String getName() {
            return "com.watchtower15";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            levels.add(level);
            lines.add(msg);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            levels.add(level);
            lines.add(format);
        }
    }

    private final MockTransport transport = new MockTransport();
    private final FakeClock clock = new FakeClock();
    private final Records records = new Records();

    private Sender sender() {
        return sender(clock);
    }

    private Sender sender(SdkClock c) {
        ClientConfig config =
                new ClientConfig(
                        new Credentials(apiKey(), METRICS, null),
                        "https://api.example.test",
                        "https://ingest.example.test",
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(2),
                        2,
                        Duration.ofMinutes(1),
                        "wt15-test",
                        c,
                        transport);
        return new Sender(config, records);
    }

    private static Sender.Request get() {
        return new Sender.Request(
                ErrorMapper.V1,
                Sender.Credential.API,
                "public.things.list",
                "GET",
                "https://api.example.test/v1/things",
                Sender.Policy.READ,
                null,
                Map.of(),
                false);
    }

    private static Sender.Request write(Sender.Policy policy, String body) {
        return new Sender.Request(
                ErrorMapper.V1,
                Sender.Credential.API,
                "public.things.create",
                "POST",
                "https://api.example.test/v1/things",
                policy,
                body.getBytes(StandardCharsets.UTF_8),
                Map.of("Content-Type", "application/json"),
                false);
    }

    private static ApiConnectionException refused() {
        return new ApiConnectionException("connection refused", null, false, false, false);
    }

    private static ApiConnectionException reset() {
        return new ApiConnectionException("connection reset", null, true, false, false);
    }

    private static TransportResponse status(int code, String body) {
        return MockTransport.json(code, body);
    }

    @Test
    void j15AReadRetriesAConnectionFailureAndA502ThenSucceeds() {
        transport
                .enqueueFailure(reset())
                .enqueue(status(502, "{}"))
                .enqueue(MockTransport.envelope(200, "[]"));
        Sender.Answer answer = sender().execute(get(), null);
        assertEquals(200, answer.response().status());
        assertEquals(3, transport.requests().size());
        assertEquals(2, clock.waits().size());
        assertTrue(clock.waits().get(0).compareTo(Duration.ofMillis(500)) <= 0);
        assertTrue(clock.waits().get(1).compareTo(Duration.ofSeconds(1)) <= 0);
        assertEquals(2, records.lines.stream().filter(l -> l.contains("retry of")).count());
        assertEquals(List.of(Level.DEBUG, Level.DEBUG), records.levels);
    }

    @Test
    void j15A500OnAReadIsNotRetried() {
        transport.enqueue(
                MockTransport.problem(
                        500, "{\"status\":500,\"code\":\"server_error\",\"detail\":\"boom\"}"));
        assertThrows(ServerException.class, () -> sender().execute(get(), null));
        assertEquals(1, transport.requests().size());
        assertTrue(clock.waits().isEmpty());
    }

    @Test
    void j15RetriesStopAtMaxRetriesAndThrowTheLastFailure() {
        transport.enqueue(status(503, "{}"), status(503, "{}"), status(503, "{}"));
        assertThrows(RuntimeException.class, () -> sender().execute(get(), null));
        assertEquals(3, transport.requests().size());
        transport.enqueue(status(503, "{}"));
        RequestOptions none = RequestOptions.builder().maxRetries(0).build();
        assertThrows(RuntimeException.class, () -> sender().execute(get(), none));
        assertEquals(4, transport.requests().size());
    }

    @Test
    void j14AnEdgeHtml502KeepsItsCfRayAfterTheRetries() {
        TransportResponse html =
                MockTransport.answer(
                        502,
                        Map.of(
                                "content-type", List.of("text/html"),
                                "cf-ray", List.of("8a1b2c3d4e5f-LHR")),
                        "<html>Bad gateway</html>");
        transport.enqueue(html, html, html);
        UnexpectedResponseException e =
                assertThrows(
                        UnexpectedResponseException.class, () -> sender().execute(get(), null));
        assertEquals("8a1b2c3d4e5f-LHR", e.cfRay().orElseThrow());
        assertEquals(3, transport.requests().size());
        assertEquals("public.things.list", e.operation().orElseThrow());
    }

    @Test
    void j16AKeyedWriteIsResentWithTheSameBodyAndKeyAndAReplayIsASuccess() {
        transport.enqueue(status(503, "{}"));
        transport.enqueue(
                MockTransport.answer(
                        200,
                        Map.of(
                                "content-type", List.of("application/json"),
                                "idempotent-replayed", List.of("true")),
                        "{\"data\":{}}"));
        Sender.Answer answer =
                sender().execute(write(Sender.Policy.IDEMPOTENT_WRITE, "{\"a\":1}"), null);
        assertTrue(answer.info().replayed());
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals(2, sent.size());
        String key = sent.get(0).headers().get("Idempotency-Key").get(0);
        assertEquals(36, key.length());
        assertEquals(key, sent.get(1).headers().get("Idempotency-Key").get(0));
        assertEquals(sent.get(0).body(), sent.get(1).body());
        assertEquals("{\"a\":1}", sent.get(1).body());
    }

    @Test
    void j16TheCallersKeyIsUsedAndAnUnmarkedWriteIsKeyedButOnlyConnectRetried() {
        transport.enqueue(status(503, "{}"));
        RequestOptions keyed = RequestOptions.builder().idempotencyKey("my-key-1").build();
        assertThrows(
                RuntimeException.class,
                () -> sender().execute(write(Sender.Policy.CONNECT_ONLY, "{}"), keyed));
        assertEquals(1, transport.requests().size());
        assertEquals(
                "my-key-1", transport.requests().get(0).headers().get("Idempotency-Key").get(0));
        transport.enqueueFailure(refused()).enqueue(MockTransport.envelope(201, "{}"));
        sender().execute(write(Sender.Policy.CONNECT_ONLY, "{}"), null);
        assertEquals(3, transport.requests().size());
        transport.enqueueFailure(reset());
        assertThrows(
                ApiConnectionException.class,
                () -> sender().execute(write(Sender.Policy.CONNECT_ONLY, "{}"), null));
        assertEquals(4, transport.requests().size());
    }

    @Test
    void j16AKeyWithAReadIsRefusedBeforeSending() {
        RequestOptions keyed = RequestOptions.builder().idempotencyKey("k").build();
        assertThrows(ConfigurationException.class, () -> sender().execute(get(), keyed));
        assertTrue(transport.requests().isEmpty());
    }

    @Test
    void j17A429WithARetryAfterBeyondTheCapIsThrownAtOnce() {
        transport.enqueue(
                MockTransport.answer(
                        429,
                        Map.of(
                                "content-type", List.of("application/problem+json"),
                                "retry-after", List.of("120")),
                        "{\"status\":429,\"code\":\"rate_limited\",\"detail\":\"slow\"}"));
        RateLimitException e =
                assertThrows(RateLimitException.class, () -> sender().execute(get(), null));
        assertEquals(Duration.ofMinutes(2), e.retryAfter().orElseThrow());
        assertEquals(1, transport.requests().size());
        assertTrue(clock.waits().isEmpty());
    }

    @Test
    void j17AnIngest429WithNoHeaderWaitsSixtySeconds() {
        Sender.Request push =
                new Sender.Request(
                        ErrorMapper.INGEST,
                        Sender.Credential.METRICS,
                        "metricSources.ingest",
                        "POST",
                        "https://ingest.example.test/ingest/metrics",
                        Sender.Policy.IDEMPOTENT_WRITE,
                        "{}".getBytes(StandardCharsets.UTF_8),
                        Map.of(),
                        false);
        transport.enqueue(
                MockTransport.problem(429, "{\"status\":429,\"code\":\"rate_limited\"}"),
                MockTransport.envelope(202, "{}"));
        sender().execute(push, null);
        assertEquals(List.of(Duration.ofMinutes(1)), clock.waits());
        String auth = transport.requests().get(0).headers().get("Authorization").get(0);
        assertTrue(auth.startsWith("Bearer wt15ms_"));
        assertFalse(auth.contains(METRICS));
    }

    @Test
    void j17ADailyLimitIsNeverRetried() {
        transport.enqueue(
                MockTransport.problem(
                        429, "{\"status\":429,\"code\":\"daily_limit_reached\",\"detail\":\"x\"}"));
        assertThrows(DailyLimitException.class, () -> sender().execute(get(), null));
        assertEquals(1, transport.requests().size());
    }

    @Test
    void j22ADeprecationHeaderLogsOneWarningForTwoCallsOfOneOperation() {
        TransportResponse old =
                MockTransport.answer(
                        200,
                        Map.of(
                                "content-type", List.of("application/json"),
                                "deprecation", List.of("true"),
                                "sunset", List.of("Sat, 01 Jan 2028 00:00:00 GMT")),
                        "{\"data\":[]}");
        transport.enqueue(old, old);
        Sender sender = sender();
        sender.execute(get(), null);
        sender.execute(get(), null);
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < records.levels.size(); i++) {
            if (records.levels.get(i) == Level.WARNING) {
                warnings.add(records.lines.get(i));
            }
        }
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("public.things.list"));
        assertTrue(warnings.get(0).contains("2028"));
    }

    @Test
    void j5ARequestsExceptionAndItsLogLinesNeverCarryACredential() {
        transport.enqueue(
                MockTransport.problem(
                        401, "{\"status\":401,\"code\":\"unauthenticated\",\"detail\":\"no\"}"));
        String key = apiKey();
        RuntimeException e =
                assertThrows(RuntimeException.class, () -> sender().execute(get(), null));
        assertFalse(e.toString().contains(key));
        assertFalse(String.valueOf(e.getMessage()).contains(key));
        assertFalse(transport.requests().get(0).toString().contains(key));
        assertFalse(String.join("\n", records.lines).contains(key));
    }

    @Test
    void anEmptyAnswerWhereABodyWasExpectedIsUnexpectedButA204IsFineWhenTheSpecSaysSo() {
        transport.enqueue(status(204, ""));
        assertThrows(UnexpectedResponseException.class, () -> sender().execute(get(), null));
        Sender.Request empty =
                new Sender.Request(
                        ErrorMapper.V1,
                        Sender.Credential.API,
                        "public.things.delete",
                        "DELETE",
                        "https://api.example.test/v1/things/1",
                        Sender.Policy.IDEMPOTENT_WRITE,
                        null,
                        Map.of(),
                        true);
        transport.enqueue(status(204, ""));
        assertEquals(204, sender().execute(empty, null).response().status());
    }

    @Test
    void aCallsOwnConnectTimeoutAboveItsTimeoutIsRefused() {
        RequestOptions bad =
                RequestOptions.builder()
                        .timeout(Duration.ofSeconds(1))
                        .connectTimeout(Duration.ofSeconds(5))
                        .build();
        assertThrows(ConfigurationException.class, () -> sender().execute(get(), bad));
    }

    @Test
    void j19AsyncTwinOfJ15RetriesWithoutSleepingAThread() {
        transport
                .enqueueFailure(reset())
                .enqueue(status(502, "{}"))
                .enqueue(MockTransport.envelope(200, "[]"));
        Sender.Answer answer = sender().executeAsync(get(), null).join();
        assertEquals(200, answer.response().status());
        assertEquals(2, clock.waits().size());
        transport.enqueue(
                MockTransport.problem(
                        500, "{\"status\":500,\"code\":\"server_error\",\"detail\":\"boom\"}"));
        CompletionException e =
                assertThrows(
                        CompletionException.class, () -> sender().executeAsync(get(), null).join());
        assertInstanceOf(ServerException.class, e.getCause());
    }
}
