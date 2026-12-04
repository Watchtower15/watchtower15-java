package com.watchtower15.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.Diagnostics;
import com.watchtower15.JsonObject;
import com.watchtower15.RequestOptions;
import com.watchtower15.api.models.ScansView;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.WaiterTimeoutException;
import com.watchtower15.testing.FakeClock;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

/** J20 (request()'s refusals), J21 (the scan waiter) and the diagnostics. */
class RequestAndWaiterTest {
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

    private void refused(String method, String path, Map<String, ?> params) {
        ConfigurationException e =
                assertThrows(
                        ConfigurationException.class,
                        () -> runner().request(method, path, params, null),
                        method + " " + path);
        assertFalse(String.valueOf(e.getMessage()).isEmpty());
        assertTrue(transport.requests().isEmpty(), method + " " + path);
    }

    @Test
    void j20RequestRefusesWhatItMustBeforeSending() {
        refused("GET", "/me/../x", Map.of());
        refused("GET", "/a%2fb", Map.of());
        refused("GET", "/a%2Eb", Map.of());
        refused("GET", "https://evil.test/x", Map.of());
        refused("GET", "/x?y=1", Map.of());
        refused("GET", "/x#y", Map.of());
        refused("GET", "/x\u0001", Map.of());
        refused("GET", "x", Map.of());
        refused("GET", "/things/{id}", Map.of());
        refused("GET", "/things/{id}", Map.of("id", true));
        refused("GET", "/things/{id}", Map.of("id", ""));
        refused("HEAD", "/x", Map.of());
        refused("TRACE", "/x", Map.of());
    }

    @Test
    void j20AKeyWithAGetOrAPatchIsRefused() {
        RequestOptions keyed = RequestOptions.builder().idempotencyKey("k").build();
        assertThrows(
                ConfigurationException.class,
                () -> runner().request("GET", "/things", Map.of(), keyed));
        assertThrows(
                ConfigurationException.class,
                () -> runner().request("PATCH", "/things", Map.of(), keyed));
        assertTrue(transport.requests().isEmpty());
    }

    @Test
    void requestFillsPlaceholdersAndSendsTheRestByMethod() {
        transport.enqueue(
                MockTransport.envelope(200, "{}"),
                MockTransport.envelope(200, "{}"),
                MockTransport.envelope(200, "{}"));
        Map<String, Object> getParams = new LinkedHashMap<>();
        getParams.put("id", "a b");
        getParams.put("z", 1L);
        getParams.put("a", true);
        runner().request("get", "/things/{id}", getParams, null);
        Map<String, Object> putParams = new LinkedHashMap<>();
        putParams.put("id", 7);
        putParams.put("name", "n");
        runner().request("PUT", "/things/{id}", putParams, null);
        runner().request("PATCH", "/things", Map.of("x", 1), null);
        List<MockTransport.Recorded> sent = transport.requests();
        assertEquals("https://api.example.test/v1/things/a%20b?a=1&z=1", sent.get(0).url());
        assertFalse(sent.get(0).headers().containsKey("Idempotency-Key"));
        assertEquals("https://api.example.test/v1/things/7", sent.get(1).url());
        assertEquals("{\"name\":\"n\"}", sent.get(1).body());
        assertEquals(36, sent.get(1).headers().get("Idempotency-Key").get(0).length());
        assertFalse(sent.get(2).headers().containsKey("Idempotency-Key"));
        assertEquals("{\"x\":1}", sent.get(2).body());
    }

    @Test
    void aRequestAnswered204IsTheEnvelopeWithNullData() {
        transport.enqueue(MockTransport.answer(204, Map.of(), ""));
        JsonObject envelope = runner().request("DELETE", "/things/1", Map.of(), null);
        assertTrue(envelope.get("data").isNull());
        transport.enqueue(MockTransport.answer(204, Map.of(), ""));
        assertTrue(
                runner().requestAsync("PUT", "/things/1", Map.of(), null)
                        .join()
                        .get("data")
                        .isNull());
    }

    private static String scan(String status) {
        return "{\"uuid\":\"s1\",\"status\":\""
                + status
                + "\",\"domain_uuid\":\"d1\",\"scan_type\":\"x\"}";
    }

    private com.watchtower15.api.services.ScansService scans(OperationRunner runner) {
        return new com.watchtower15.internal.generated.ScansServiceImpl(runner);
    }

    @Test
    void j21TheWaiterPollsUntilFinishedAndRefusesBadBoundsFirst() {
        transport.enqueue(
                MockTransport.envelope(200, scan("queued")),
                MockTransport.envelope(200, scan("running")),
                MockTransport.envelope(200, scan("completed")));
        OperationRunner runner = runner();
        ScansView done =
                runner.scanWaiter()
                        .awaitFinished(
                                scans(runner),
                                "s1",
                                Duration.ofSeconds(120),
                                Duration.ofSeconds(5));
        assertEquals("completed", done.status());
        assertEquals(3, transport.requests().size());
        assertEquals(List.of(Duration.ofSeconds(5), Duration.ofSeconds(5)), clock.waits());
        assertThrows(
                ConfigurationException.class,
                () ->
                        runner.scanWaiter()
                                .awaitFinished(
                                        scans(runner),
                                        "s1",
                                        Duration.ofSeconds(10),
                                        Duration.ofMillis(500)));
        assertThrows(
                ConfigurationException.class,
                () ->
                        runner.scanWaiter()
                                .awaitFinished(
                                        scans(runner),
                                        "s1",
                                        Duration.ofSeconds(-1),
                                        Duration.ofSeconds(5)));
        assertEquals(3, transport.requests().size());
    }

    @Test
    void j21AScanThatNeverFinishesTimesOutCarryingTheLastScan() {
        for (int i = 0; i < 5; i++) {
            transport.enqueue(MockTransport.envelope(200, scan("running")));
        }
        OperationRunner runner = runner();
        WaiterTimeoutException e =
                assertThrows(
                        WaiterTimeoutException.class,
                        () ->
                                runner.scanWaiter()
                                        .awaitFinished(
                                                scans(runner),
                                                "s1",
                                                Duration.ofSeconds(10),
                                                Duration.ofSeconds(5)));
        assertEquals("running", e.scan().orElseThrow().status());
        assertEquals(3, transport.requests().size());
        assertEquals(
                Duration.ofSeconds(10),
                clock.waits().stream().reduce(Duration.ZERO, Duration::plus));
    }

    @Test
    void j21TheAsyncWaiterDoesTheSameWithoutSleeping() {
        transport.enqueue(
                MockTransport.envelope(200, scan("running")),
                MockTransport.envelope(200, scan("failed")));
        OperationRunner runner = runner();
        ScansView done =
                runner.scanWaiter()
                        .awaitFinishedAsync(
                                new com.watchtower15.internal.generated.ScansServiceAsyncImpl(
                                        runner),
                                "s1",
                                Duration.ofSeconds(60),
                                Duration.ofSeconds(5))
                        .join();
        assertEquals("failed", done.status());
        assertEquals(List.of(Duration.ofSeconds(5)), clock.waits());
        for (int i = 0; i < 3; i++) {
            transport.enqueue(MockTransport.envelope(200, scan("queued")));
        }
        CompletionException e =
                assertThrows(
                        CompletionException.class,
                        () ->
                                runner.scanWaiter()
                                        .awaitFinishedAsync(
                                                new com.watchtower15.internal.generated
                                                        .ScansServiceAsyncImpl(runner),
                                                "s1",
                                                Duration.ofSeconds(5),
                                                Duration.ofSeconds(5))
                                        .join());
        assertInstanceOf(WaiterTimeoutException.class, e.getCause());
    }

    @Test
    void reachabilityNamesWhoAnsweredAndNeverACredential() {
        transport.enqueue(
                MockTransport.problem(401, "{\"status\":401,\"code\":\"unauthenticated\"}"),
                MockTransport.answer(
                        502,
                        Map.of(
                                "content-type", List.of("text/html"),
                                "cf-ray", List.of("abc-LHR")),
                        "<html></html>"));
        Diagnostics.Report report =
                Diagnostics.reachability(
                        "https://api.example.test/v1", "https://ingest.example.test", transport);
        assertEquals(Diagnostics.Status.OK, report.checks().get(0).status());
        assertEquals(Diagnostics.Status.PROXY, report.checks().get(1).status());
        assertTrue(report.checks().get(1).text().contains("CF-Ray abc-LHR"));
        assertFalse(report.ok());
        assertFalse(transport.requests().get(0).headers().containsKey("Authorization"));
    }
}
