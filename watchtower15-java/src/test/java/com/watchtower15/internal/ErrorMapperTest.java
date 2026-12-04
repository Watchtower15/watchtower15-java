package com.watchtower15.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.AuthenticationException;
import com.watchtower15.errors.DailyLimitException;
import com.watchtower15.errors.InvalidRequestException;
import com.watchtower15.errors.LimitReachedException;
import com.watchtower15.errors.LogVolumeLimitException;
import com.watchtower15.errors.NotFoundException;
import com.watchtower15.errors.PayloadTooLargeException;
import com.watchtower15.errors.PaymentRequiredException;
import com.watchtower15.errors.PermissionException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.errors.ServerException;
import com.watchtower15.errors.ServiceUnavailableException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.internal.generated.House;
import com.watchtower15.testing.MockTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** J13 and J14: every row of SDK 02's mapping table, /v1 and ingest, and an edge's HTML. */
class ErrorMapperTest {
    private static final Instant NOW = Instant.parse("2026-12-04T12:00:00Z");

    private static Class<? extends ApiException> classOf(String kind) {
        return switch (kind) {
            case "unexpected_response" -> UnexpectedResponseException.class;
            case "invalid_request" -> InvalidRequestException.class;
            case "authentication" -> AuthenticationException.class;
            case "payment_required" -> PaymentRequiredException.class;
            case "permission" -> PermissionException.class;
            case "not_found" -> NotFoundException.class;
            case "payload_too_large" -> PayloadTooLargeException.class;
            case "limit_reached" -> LimitReachedException.class;
            case "daily_limit" -> DailyLimitException.class;
            case "rate_limit" -> RateLimitException.class;
            case "log_volume_limit" -> LogVolumeLimitException.class;
            case "service_unavailable" -> ServiceUnavailableException.class;
            case "server" -> ServerException.class;
            case "api" -> ApiException.class;
            default -> throw new AssertionError(kind);
        };
    }

    private static TransportResponse answer(String api, String status, String code) {
        int n =
                switch (status) {
                    case "3xx" -> 302;
                    case "not_json" -> 502;
                    case "other_5xx" -> 507;
                    case "other_4xx" -> 409;
                    default -> Integer.parseInt(status);
                };
        if (status.equals("not_json")) {
            return MockTransport.answer(
                    n,
                    Map.of(
                            "content-type",
                            List.of("text/html"),
                            "cf-ray",
                            List.of("8a1b2c3d4e5f-LHR")),
                    "<html>bad gateway</html>");
        }
        if (status.equals("3xx")) {
            return MockTransport.answer(
                    n, Map.of("location", List.of("https://elsewhere.example/x?secret=1")), "");
        }
        String c = code.isEmpty() ? "some_other_code" : code;
        if (api.equals("ingest")) {
            return MockTransport.json(
                    n,
                    "{\"status\":\"failure\",\"data\":{\"code\":\""
                            + c
                            + "\"},\"message\":\"nope\"}");
        }
        return MockTransport.problem(
                n, "{\"code\":\"" + c + "\",\"status\":" + n + ",\"detail\":\"nope\"}");
    }

    @Test
    void j13_each_row_of_the_table_gives_its_class() {
        int checked = 0;
        for (String[] row : House.ERROR_MAP) {
            if (row[1].equals("no_answer")) {
                continue;
            }
            ApiException e =
                    ErrorMapper.map(
                            answer(row[0], row[1], row[2]), row[0], "public.test.op", NOW, null);
            assertEquals(classOf(row[3]), e.getClass(), String.join("|", row));
            assertEquals("public.test.op", e.operation().orElseThrow());
            checked++;
        }
        assertEquals(House.ERROR_MAP.size() - 2, checked);
    }

    @Test
    void j13_codes_other_than_the_table_s_fall_to_the_status_row() {
        TransportResponse r =
                MockTransport.problem(422, "{\"code\":\"idempotency_key_reused\",\"status\":422}");
        assertEquals(
                InvalidRequestException.class,
                ErrorMapper.map(r, "v1", "op", NOW, null).getClass());
        TransportResponse limit =
                MockTransport.problem(
                        422, "{\"code\":\"limit_reached\",\"status\":422,\"limit\":5,\"used\":5}");
        LimitReachedException l =
                (LimitReachedException) ErrorMapper.map(limit, "v1", "op", NOW, null);
        assertEquals(5, l.limit().orElseThrow());
        assertEquals(5, l.used().orElseThrow());
        TransportResponse invalid =
                MockTransport.problem(
                        422,
                        "{\"code\":\"validation\",\"status\":422,\"errors\":{\"name\":[\"is required\"]}}");
        assertEquals(
                List.of("is required"),
                ((InvalidRequestException) ErrorMapper.map(invalid, "v1", "op", NOW, null))
                        .errors()
                        .get("name"));
        TransportResponse stop =
                MockTransport.json(
                        429,
                        "{\"status\":\"failure\",\"data\":{\"code\":\"log_volume_limit_reached\",\"resumes_at\":1790000000000}}");
        RateLimitException rl =
                (RateLimitException) ErrorMapper.map(stop, "ingest", "op", NOW, null);
        assertEquals(LogVolumeLimitException.class, rl.getClass());
        assertEquals(Instant.ofEpochMilli(1790000000000L), rl.resumesAt().orElseThrow());
    }

    @Test
    void j13_retry_after_is_seconds_or_a_date_and_request_ids_come_from_the_header_or_the_body() {
        TransportResponse r =
                MockTransport.answer(
                        429,
                        Map.of(
                                "content-type",
                                List.of("application/problem+json"),
                                "retry-after",
                                List.of("120"),
                                "x-request-id",
                                List.of("req-h")),
                        "{\"code\":\"x\",\"status\":429,\"request_id\":\"req-b\"}");
        ApiException e = ErrorMapper.map(r, "v1", "op", NOW, null);
        assertEquals(Duration.ofMinutes(2), e.retryAfter().orElseThrow());
        assertEquals("req-b", e.requestId().orElseThrow());
        assertEquals("req-h", e.responseInfo().orElseThrow().requestId().orElseThrow());
        assertEquals(
                Duration.ofMinutes(1),
                ErrorMapper.retryAfter(
                                Map.of("retry-after", List.of("Fri, 04 Dec 2026 12:01:00 GMT")),
                                NOW)
                        .orElseThrow());
        assertTrue(ErrorMapper.retryAfter(Map.of("retry-after", List.of("soon")), NOW).isEmpty());
    }

    @Test
    void j14_an_edge_s_html_keeps_the_ray_and_a_redirect_names_only_the_host() {
        ApiException e = ErrorMapper.map(answer("v1", "not_json", ""), "v1", "op", NOW, null);
        UnexpectedResponseException u = (UnexpectedResponseException) e;
        assertEquals("8a1b2c3d4e5f-LHR", u.cfRay().orElseThrow());
        assertEquals("text/html", u.contentType().orElseThrow());
        assertTrue(u.getMessage().contains("CF-Ray 8a1b2c3d4e5f-LHR"), u.getMessage());
        ApiException redirect = ErrorMapper.map(answer("v1", "3xx", ""), "v1", "op", NOW, null);
        assertTrue(redirect.getMessage().contains("elsewhere.example"), redirect.getMessage());
        assertTrue(
                !redirect.getMessage().contains("secret") && !redirect.getMessage().contains("/x"),
                redirect.getMessage());
    }

    @Test
    void response_info_reads_the_request_id_replay_and_rate_limit() {
        TransportResponse r =
                MockTransport.answer(
                        200,
                        Map.of(
                                "x-request-id",
                                List.of("rq1"),
                                "idempotent-replayed",
                                List.of("true"),
                                "x-ratelimit-limit",
                                List.of("100"),
                                "x-ratelimit-remaining",
                                List.of("7"),
                                "x-ratelimit-reset",
                                List.of("1790000000")),
                        "{}");
        var info = ErrorMapper.info(r, "public.servers.list");
        assertEquals("rq1", info.requestId().orElseThrow());
        assertTrue(info.replayed());
        assertEquals(7, info.rateLimit().orElseThrow().remaining().orElseThrow());
        assertEquals(
                Instant.ofEpochSecond(1790000000L),
                info.rateLimit().orElseThrow().resetsAt().orElseThrow());
    }
}
