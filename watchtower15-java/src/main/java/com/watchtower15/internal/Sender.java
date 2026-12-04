package com.watchtower15.internal;

import com.watchtower15.RequestOptions;
import com.watchtower15.ResponseInfo;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.internal.generated.House;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;

/**
 * Runs one request through the retries and the error mapper. It is the only place that sets <code>
 * Authorization</code>.
 */
public final class Sender {
    /** Which credential a request carries. */
    public enum Credential {
        /** The API key. */
        API,
        /** The metric source token. */
        METRICS,
        /** The log source token. */
        LOGS
    }

    /** What a call may retry: the IR's <code>retry_policy</code>. */
    public enum Policy {
        /** A GET. */
        READ,
        /** A write the spec marks idempotent, and the ingest pushes. */
        IDEMPOTENT_WRITE,
        /** Any other write: retried only when nothing was sent. */
        CONNECT_ONLY;

        /** The policy of an operation table row's <code>retryPolicy</code>. */
        public static Policy of(String spec) {
            return switch (spec) {
                case "read", "Read" -> READ;
                case "idempotent_write", "IdempotentWrite" -> IDEMPOTENT_WRITE;
                case "connect_only", "ConnectOnly" -> CONNECT_ONLY;
                default -> throw new IllegalArgumentException("unknown retry policy " + spec);
            };
        }
    }

    /** One request to send. */
    public static final class Request {
        private final String api;
        private final Credential credential;
        private final String operation;
        private final String method;
        private final String url;
        private final Policy policy;
        private final byte @Nullable [] body;
        private final Map<String, String> headers;
        private final boolean noContentIsSuccess;

        /** A request; the body and extra headers may be empty. */
        @SuppressWarnings("checkstyle:ParameterNumber")
        public Request(
                String api,
                Credential credential,
                String operation,
                String method,
                String url,
                Policy policy,
                byte @Nullable [] body,
                Map<String, String> headers,
                boolean noContentIsSuccess) {
            this.api = api;
            this.credential = credential;
            this.operation = operation;
            this.method = method;
            this.url = url;
            this.policy = policy;
            this.body = body == null ? null : body.clone();
            this.headers = Map.copyOf(headers);
            this.noContentIsSuccess = noContentIsSuccess;
        }
    }

    /** What came back: the answer and what its headers say. */
    public static final class Answer {
        private final TransportResponse response;
        private final ResponseInfo info;

        Answer(TransportResponse response, ResponseInfo info) {
            this.response = response;
            this.info = info;
        }

        /** The transport's answer. */
        public TransportResponse response() {
            return response;
        }

        /** The status, headers, request id and replay flag. */
        public ResponseInfo info() {
            return info;
        }
    }

    private static final class Settings {
        private final TransportOptions transport;
        private final int maxRetries;
        private final Duration maxWait;

        Settings(TransportOptions transport, int maxRetries, Duration maxWait) {
            this.transport = transport;
            this.maxRetries = maxRetries;
            this.maxWait = maxWait;
        }
    }

    private static final class Step {
        private final @Nullable Answer answer;
        private final @Nullable Duration wait;

        Step(@Nullable Answer answer, @Nullable Duration wait) {
            this.answer = answer;
            this.wait = wait;
        }
    }

    private final ClientConfig config;
    private final System.Logger logger;
    private final DeprecationNotices deprecations;

    /** A sender over a client's configuration, logging to the SDK's own logger. */
    public Sender(ClientConfig config) {
        this(config, System.getLogger("com.watchtower15"));
    }

    /** A sender logging to the given logger (a test gives its own). */
    public Sender(ClientConfig config, System.Logger logger) {
        this.config = config;
        this.logger = logger;
        this.deprecations = new DeprecationNotices(logger);
    }

    /** Sends the request and answers, or throws. */
    public Answer execute(Request request, @Nullable RequestOptions options) {
        Settings settings = settings(options);
        TransportRequest built = build(request, options);
        for (int attempt = 1; ; attempt++) {
            TransportResponse response;
            try {
                response = transmit(request, built, settings);
            } catch (ApiConnectionException e) {
                ApiConnectionException failure = forOperation(e, request.operation);
                Duration wait = connectionWait(request, failure, attempt, settings);
                if (wait == null) {
                    throw failure;
                }
                pause(wait);
                continue;
            }
            Step step = after(request, response, attempt, settings);
            if (step.answer != null) {
                return step.answer;
            }
            pause(java.util.Objects.requireNonNull(step.wait));
        }
    }

    /** As execute, on the async surface: no thread sleeps. */
    public CompletableFuture<Answer> executeAsync(
            Request request, @Nullable RequestOptions options) {
        CompletableFuture<Answer> result = new CompletableFuture<>();
        try {
            Settings settings = settings(options);
            attemptAsync(request, build(request, options), settings, 1, result);
        } catch (RuntimeException e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    @SuppressWarnings("FutureReturnValueIgnored") // every outcome is routed into `result`
    private void attemptAsync(
            Request request,
            TransportRequest built,
            Settings settings,
            int attempt,
            CompletableFuture<Answer> result) {
        CompletableFuture<TransportResponse> sent;
        try {
            sent = transmitAsync(request, built, settings);
        } catch (RuntimeException e) {
            sent = CompletableFuture.failedFuture(e);
        }
        sent.whenComplete((response, error) -> {
            try {
                Duration wait;
                if (error != null) {
                    Throwable cause =
                            error instanceof CompletionException && error.getCause() != null
                                    ? error.getCause()
                                    : error;
                    if (!(cause instanceof ApiConnectionException connection)) {
                        result.completeExceptionally(cause);
                        return;
                    }
                    ApiConnectionException failure = forOperation(connection, request.operation);
                    wait = connectionWait(request, failure, attempt, settings);
                    if (wait == null) {
                        result.completeExceptionally(failure);
                        return;
                    }
                } else {
                    Step step = after(request, response, attempt, settings);
                    if (step.answer != null) {
                        result.complete(step.answer);
                        return;
                    }
                    wait = java.util.Objects.requireNonNull(step.wait);
                }
                config.clock()
                        .delay(wait)
                        .whenComplete((v, e) -> {
                            if (e != null) {
                                result.completeExceptionally(e);
                            } else {
                                attemptAsync(request, built, settings, attempt + 1, result);
                            }
                        });
            } catch (RuntimeException e) {
                result.completeExceptionally(e);
            }
        });
    }

    /** The SHA-256, in hex, of the credential a request of this kind carries. */
    public String tokenHash(Credential credential) {
        String token =
                switch (credential) {
                    case API -> config.credentials().requireApiKey();
                    case METRICS -> config.credentials().requireMetricsToken();
                    case LOGS -> config.credentials().requireLogsToken();
                };
        return sha256(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The ingest API's base URL. */
    public String ingestUrl() {
        return config.ingestUrl();
    }

    /** The client's clock. */
    public com.watchtower15.SdkClock clock() {
        return config.clock();
    }

    /** The client's clock reading. */
    public java.time.Instant now() {
        return config.clock().now();
    }

    /** SHA-256 in lower-case hex. */
    public static String sha256(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder();
            for (byte b : digest) {
                out.append(Character.forDigit((b >> 4) & 15, 16))
                        .append(Character.forDigit(b & 15, 16));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private TransportResponse transmit(Request request, TransportRequest built, Settings settings) {
        if (config.transport() instanceof OperationTransport named) {
            return named.execute(request.operation, built, settings.transport);
        }
        return config.transport().execute(built, settings.transport);
    }

    private CompletableFuture<TransportResponse> transmitAsync(
            Request request, TransportRequest built, Settings settings) {
        if (config.transport() instanceof OperationTransport named) {
            return named.executeAsync(request.operation, built, settings.transport);
        }
        return config.transport().executeAsync(built, settings.transport);
    }

    private Settings settings(@Nullable RequestOptions options) {
        Duration timeout = config.timeout();
        Duration connect = config.connectTimeout();
        int retries = config.maxRetries();
        Duration maxWait = config.maxRetryWait();
        if (options != null) {
            if (options.timeout() != null) {
                timeout = options.timeout();
            }
            if (options.connectTimeout() != null) {
                connect = options.connectTimeout();
                if (connect.compareTo(timeout) > 0) {
                    throw new ConfigurationException(
                            "the connectTimeout of a call must not exceed the timeout that applies");
                }
            }
            if (options.maxRetries() != null) {
                retries = options.maxRetries();
            }
            if (options.maxRetryWait() != null) {
                maxWait = options.maxRetryWait();
            }
        }
        if (connect.compareTo(timeout) > 0) {
            connect = timeout;
        }
        return new Settings(new TransportOptions(timeout, connect), retries, maxWait);
    }

    private TransportRequest build(Request request, @Nullable RequestOptions options) {
        String token =
                switch (request.credential) {
                    case API -> config.credentials().requireApiKey();
                    case METRICS -> config.credentials().requireMetricsToken();
                    case LOGS -> config.credentials().requireLogsToken();
                };
        String key = options == null ? null : options.idempotencyKey();
        boolean write =
                request.method.equals("POST")
                        || request.method.equals("PUT")
                        || request.method.equals("DELETE");
        if (!write && key != null) {
            throw new ConfigurationException(
                    "an idempotencyKey (idempotency_key) belongs to a POST, PUT or DELETE, and "
                            + request.operation
                            + " is not one");
        }
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("User-Agent", List.of(config.userAgent()));
        headers.put("Accept", List.of("application/json"));
        headers.put("Authorization", List.of("Bearer " + token));
        if (write) {
            headers.put(
                    "Idempotency-Key", List.of(key != null ? key : UUID.randomUUID().toString()));
        }
        request.headers.forEach((name, value) -> headers.put(name, List.of(value)));
        return new TransportRequest(request.method, request.url, headers, request.body);
    }

    private Step after(
            Request request, TransportResponse response, int attempt, Settings settings) {
        ResponseInfo info = ErrorMapper.info(response, request.operation);
        deprecations.check(request.operation, response);
        int status = response.status();
        boolean empty = response.body().length == 0;
        if (status >= 200 && status <= 299) {
            if (!empty || (request.noContentIsSuccess && status == 204)) {
                return new Step(new Answer(response, info), null);
            }
            throw new UnexpectedResponseException(
                    "WatchTower15 API: an empty answer (HTTP "
                            + status
                            + ") where a body was expected",
                    new ApiException.Details()
                            .statusCode(status)
                            .headers(response.headers())
                            .operation(request.operation)
                            .responseInfo(info));
        }
        if (attempt <= settings.maxRetries && retryStatus(request.policy, status, response)) {
            java.util.Optional<Duration> given =
                    ErrorMapper.retryAfter(response.headers(), config.clock().now());
            Duration wait;
            if (given.isPresent()) {
                wait = given.get();
            } else if (status == 429 && request.api.equals(ErrorMapper.INGEST)) {
                wait = Duration.ofSeconds(House.RETRY_INGEST_429_WAIT_S);
            } else {
                wait = jitter(attempt);
            }
            if (wait.compareTo(settings.maxWait) <= 0) {
                log(request.operation, "HTTP " + status, attempt, wait);
                return new Step(null, wait);
            }
        }
        if ((status == 401 || status == 403) && request.credential == Credential.METRICS) {
            config.credentials().forgetMetricsToken();
        }
        throw ErrorMapper.map(response, request.api, request.operation, config.clock().now(), info);
    }

    private @Nullable Duration connectionWait(
            Request request, ApiConnectionException failure, int attempt, Settings settings) {
        if (attempt > settings.maxRetries || failure.isResponseTooLarge()) {
            return null;
        }
        boolean retry =
                switch (request.policy) {
                    case READ, IDEMPOTENT_WRITE -> true;
                    case CONNECT_ONLY -> !failure.wasSent();
                };
        if (!retry) {
            return null;
        }
        Duration wait = jitter(attempt);
        log(request.operation, "connection: " + failure.getMessage(), attempt, wait);
        return wait;
    }

    private static boolean retryStatus(Policy policy, int status, TransportResponse response) {
        if (policy == Policy.CONNECT_ONLY) {
            return false;
        }
        if (status == 408) {
            return true;
        }
        if (status == 429) {
            String code = ErrorMapper.codeOfBody(response.body());
            return !("daily_limit_reached".equals(code) || "log_volume_limit_reached".equals(code));
        }
        if (status == 502 || status == 503 || status == 504) {
            return true;
        }
        return policy == Policy.IDEMPOTENT_WRITE && status >= 500 && status <= 599;
    }

    private static Duration jitter(int attempt) {
        long cap = House.RETRY_BACKOFF_CAP_MS;
        long max = Math.min(cap, House.RETRY_BACKOFF_BASE_MS << Math.min(attempt - 1, 20));
        return Duration.ofMillis(ThreadLocalRandom.current().nextLong(max + 1));
    }

    private void pause(Duration wait) {
        try {
            config.clock().sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiConnectionException(
                    "the call was interrupted while it waited to retry", e, false, false, false);
        }
    }

    private void log(String operation, String reason, int attempt, Duration wait) {
        if (logger.isLoggable(System.Logger.Level.DEBUG)) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "WatchTower15 retry of "
                            + operation
                            + " ("
                            + reason
                            + "), attempt "
                            + attempt
                            + ", waiting "
                            + wait.toMillis()
                            + " ms");
        }
    }

    private static ApiConnectionException forOperation(ApiConnectionException e, String operation) {
        if (e.operation().isPresent()) {
            return e;
        }
        return new ApiConnectionException(
                java.util.Objects.requireNonNullElse(e.getMessage(), "no answer came"),
                e.getCause(),
                e.wasSent(),
                e.isTimeout(),
                e.isResponseTooLarge(),
                new ApiException.Details().operation(operation));
    }
}
