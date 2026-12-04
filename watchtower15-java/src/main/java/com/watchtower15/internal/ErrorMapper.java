package com.watchtower15.internal;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.ResponseInfo;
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
import com.watchtower15.internal.json.Json;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

/**
 * Both error shapes (problem+json and the house envelope) turned into the typed hierarchy, by SDK
 * 02's table as the IR holds it.
 */
public final class ErrorMapper {
    /** The REST API. */
    public static final String V1 = "v1";

    /** The ingest API. */
    public static final String INGEST = "ingest";

    private static final Map<String, BiFunction<String, ApiException.Details, ApiException>>
            CLASSES = new HashMap<>();
    private static final Map<String, String> TABLE = new HashMap<>();

    static {
        CLASSES.put("unexpected_response", UnexpectedResponseException::new);
        CLASSES.put("invalid_request", InvalidRequestException::new);
        CLASSES.put("authentication", AuthenticationException::new);
        CLASSES.put("payment_required", PaymentRequiredException::new);
        CLASSES.put("permission", PermissionException::new);
        CLASSES.put("not_found", NotFoundException::new);
        CLASSES.put("payload_too_large", PayloadTooLargeException::new);
        CLASSES.put("limit_reached", LimitReachedException::new);
        CLASSES.put("daily_limit", DailyLimitException::new);
        CLASSES.put("rate_limit", RateLimitException::new);
        CLASSES.put("log_volume_limit", LogVolumeLimitException::new);
        CLASSES.put("service_unavailable", ServiceUnavailableException::new);
        CLASSES.put("server", ServerException::new);
        CLASSES.put("api", ApiException::new);
        for (String[] row : House.ERROR_MAP) {
            TABLE.put(row[0] + "|" + row[1] + "|" + row[2], row[3]);
        }
    }

    private ErrorMapper() {}

    /** The kind (a key of the class table) of a status and code on an API. */
    static String kind(String api, int status, @Nullable String code) {
        String exact = TABLE.get(api + "|" + status + "|" + (code == null ? "" : code));
        if (exact != null) {
            return exact;
        }
        String byStatus = TABLE.get(api + "|" + status + "|");
        if (byStatus != null) {
            return byStatus;
        }
        String other = TABLE.get(api + "|" + (status >= 500 ? "other_5xx" : "other_4xx") + "|");
        if (other == null) {
            throw new IllegalStateException("the error table has no row for " + api + " " + status);
        }
        return other;
    }

    /** The <code>Retry-After</code> of an answer, a delta in seconds or an HTTP date, or empty. */
    public static Optional<Duration> retryAfter(Map<String, List<String>> headers, Instant now) {
        List<String> values = headers.get("retry-after");
        if (values == null || values.isEmpty()) {
            return Optional.empty();
        }
        String v = values.get(0).strip();
        if (v.isEmpty()) {
            return Optional.empty();
        }
        if (v.matches("[0-9]{1,9}")) {
            return Optional.of(Duration.ofSeconds(Long.parseLong(v)));
        }
        try {
            Instant at = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Optional.of(at.isAfter(now) ? Duration.between(now, at) : Duration.ZERO);
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /**
     * The facts of an answer whose header names are lower-cased: <code>X-Request-Id</code>, <code>
     * Idempotent-Replayed</code> and the <code>X-RateLimit-*</code> trio.
     */
    public static ResponseInfo info(TransportResponse response, @Nullable String operation) {
        String requestId = response.header("x-request-id").orElse("");
        com.watchtower15.RateLimit rate = null;
        Optional<Double> limit = number(response.header("x-ratelimit-limit"));
        if (limit.isPresent()) {
            long remaining =
                    number(response.header("x-ratelimit-remaining"))
                            .map(Double::longValue)
                            .orElse(0L);
            Instant reset =
                    number(response.header("x-ratelimit-reset"))
                            .map(d -> Instant.ofEpochSecond(d.longValue()))
                            .orElse(null);
            rate = new com.watchtower15.RateLimit(limit.get().longValue(), remaining, reset);
        }
        boolean replayed =
                response.header("idempotent-replayed")
                        .map(h -> h.equalsIgnoreCase("true"))
                        .orElse(false);
        return new ResponseInfo(
                response.status(),
                response.headers(),
                requestId.isEmpty() ? null : requestId,
                operation,
                replayed,
                rate);
    }

    private static Optional<Double> number(Optional<String> text) {
        if (text.isEmpty() || text.get().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Double.parseDouble(text.get().strip()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** The error code a body carries, or null: what decides whether a 429 is worth a retry. */
    static @Nullable String codeOfBody(byte[] body) {
        return codeOf(object(body));
    }

    private static @Nullable JsonObject object(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            JsonValue v = Json.parse(new String(body, java.nio.charset.StandardCharsets.UTF_8));
            return v.isObject() ? v.asObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable String text(@Nullable JsonObject o, String name) {
        return o != null && o.has(name) && o.get(name).isString() ? o.get(name).asString() : null;
    }

    /** The error code of a body: <code>code</code>, else <code>data.code</code>. */
    static @Nullable String codeOf(@Nullable JsonObject body) {
        String code = text(body, "code");
        if (code != null) {
            return code;
        }
        if (body != null && body.has("data") && body.get("data").isObject()) {
            return text(body.get("data").asObject(), "code");
        }
        return null;
    }

    private static @Nullable String host(@Nullable String location) {
        if (location == null || location.isBlank()) {
            return null;
        }
        try {
            return new URI(location).getHost();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** The error an answer that is not a success is. */
    public static ApiException map(
            TransportResponse response,
            String api,
            String operation,
            Instant now,
            @Nullable ResponseInfo given) {
        int status = response.status();
        ResponseInfo info = given != null ? given : info(response, operation);
        String contentType = response.header("content-type").orElse("");
        String cfRay = response.header("cf-ray").orElse("");
        String headerRequestId = response.header("x-request-id").orElse("");
        Optional<Duration> wait = retryAfter(response.headers(), now);
        ApiException.Details details =
                new ApiException.Details()
                        .statusCode(status)
                        .headers(response.headers())
                        .operation(operation)
                        .responseInfo(info)
                        .retryAfter(wait.orElse(null))
                        .cfRay(cfRay.isEmpty() ? null : cfRay)
                        .contentType(contentType.isEmpty() ? null : contentType);
        if (status >= 300 && status <= 399) {
            String host = host(response.header("location").orElse(null));
            return new UnexpectedResponseException(
                    "WatchTower15 API: redirect not followed (HTTP "
                            + status
                            + (host != null ? ", to " + host : "")
                            + ")",
                    details);
        }
        JsonObject body = object(response.body());
        boolean isProblem =
                body != null
                        && (contentType
                                        .toLowerCase(Locale.ROOT)
                                        .contains("application/problem+json")
                                || (text(body, "code") != null
                                        && body.has("status")
                                        && body.get("status").isNumber()));
        boolean isEnvelope = body != null && "failure".equals(text(body, "status"));
        if (body == null || !(isProblem || isEnvelope)) {
            List<String> parts = new ArrayList<>();
            parts.add("HTTP " + status);
            if (!contentType.isEmpty()) {
                parts.add(
                        contentType.contains(";")
                                ? contentType.substring(0, contentType.indexOf(';'))
                                : contentType);
            }
            if (!cfRay.isEmpty()) {
                parts.add("CF-Ray " + cfRay);
            }
            details.requestId(headerRequestId.isEmpty() ? null : headerRequestId);
            return new UnexpectedResponseException(
                    "WatchTower15 API: an edge or proxy answered, not WatchTower15 ("
                            + String.join(", ", parts)
                            + ")",
                    details);
        }
        String code = codeOf(body);
        String detail = text(body, "detail") != null ? text(body, "detail") : text(body, "message");
        String bodyRequestId = text(body, "request_id");
        String requestId =
                bodyRequestId != null && !bodyRequestId.isEmpty()
                        ? bodyRequestId
                        : (headerRequestId.isEmpty() ? null : headerRequestId);
        if (info.requestId().isEmpty() && requestId != null) {
            info = info.withRequestId(requestId);
            details.responseInfo(info);
        }
        List<String> parts = new ArrayList<>();
        parts.add("HTTP " + status);
        if (code != null) {
            parts.add(code);
        }
        if (requestId != null) {
            parts.add("request " + requestId);
        }
        String message =
                "WatchTower15 API: "
                        + (detail != null ? detail : "the request failed")
                        + " ("
                        + String.join(", ", parts)
                        + ")";
        details.errorCode(code).detail(detail).requestId(requestId).problem(body);
        BiFunction<String, ApiException.Details, ApiException> factory =
                CLASSES.get(kind(api, status, code));
        if (factory == null) {
            throw new IllegalStateException("the error table names a kind with no class");
        }
        return factory.apply(message, details);
    }
}
