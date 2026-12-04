package com.watchtower15.internal;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.RawResponse;
import com.watchtower15.RequestOptions;
import com.watchtower15.ResponseInfo;
import com.watchtower15.api.AsyncPage;
import com.watchtower15.api.Page;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.internal.json.Codec;
import com.watchtower15.internal.json.Codecs;
import com.watchtower15.internal.json.JacksonWriter;
import com.watchtower15.internal.json.Json;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/** Runs the operations the generated services name: the one seam to the transport. */
public final class OperationRunner {
    private final ClientConfig config;
    private final Sender sender;
    private final ScanWaiter scanWaiter;

    /** A runner over a client's configuration. */
    public OperationRunner(ClientConfig config) {
        this.config = config;
        this.sender = new Sender(config);
        this.scanWaiter = new ScanWaiter(config.clock());
    }

    /** The sender every call goes through. */
    public Sender sender() {
        return sender;
    }

    /** The configuration the runner works under. */
    public ClientConfig config() {
        return config;
    }

    /** The scan waiter of this client. */
    public ScanWaiter scanWaiter() {
        return scanWaiter;
    }

    /** Runs a call that answers with data. */
    public <T> T send(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        Sender.Answer answer = sender.execute(request(spec, path, params), options);
        return data(spec, answer, codec);
    }

    /** Runs a paged call. */
    public <T> Page<T> page(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        Sender.Answer answer = sender.execute(request(spec, path, params), options);
        return pageOf(spec, path, params, item, options, answer);
    }

    /** Runs a call that answers with no content. */
    public void sendEmpty(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        sender.execute(request(spec, path, params), options);
    }

    private static final java.util.Set<String> REQUEST_METHODS =
            java.util.Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final java.util.regex.Pattern PLACEHOLDER =
            java.util.regex.Pattern.compile("\\{([A-Za-z0-9_]+)\\}");

    /** An operation newer than the installed SDK, through the same auth, retries and errors. */
    public JsonObject request(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options) {
        return envelope(sender.execute(rawRequest(method, path, params), options));
    }

    /** As request, with the status, headers and request id. */
    public RawResponse<JsonObject> requestRaw(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options) {
        Sender.Answer answer = sender.execute(rawRequest(method, path, params), options);
        return RawResponse.of(envelope(answer), answer.info());
    }

    /** As requestRaw, on the async surface. */
    public CompletableFuture<RawResponse<JsonObject>> requestRawAsync(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options) {
        Sender.Request built;
        try {
            built = rawRequest(method, path, params);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        return sender.executeAsync(built, options)
                .thenApply(a -> RawResponse.of(envelope(a), a.info()));
    }

    /** As request, on the async surface. */
    public CompletableFuture<JsonObject> requestAsync(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options) {
        Sender.Request built;
        try {
            built = rawRequest(method, path, params);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        return sender.executeAsync(built, options).thenApply(OperationRunner::envelope);
    }

    private static JsonObject envelope(Sender.Answer answer) {
        if (answer.response().body().length == 0) {
            return JsonObject.of(Map.of("data", JsonValue.nullValue()));
        }
        JsonValue value;
        try {
            value = Json.parse(answer.response().bodyText());
        } catch (ConfigurationException e) {
            throw new UnexpectedResponseException(
                    "WatchTower15 API: the answer is not valid JSON",
                    new ApiException.Details()
                            .statusCode(answer.response().status())
                            .responseInfo(answer.info()));
        }
        if (!value.isObject()) {
            throw new UnexpectedResponseException(
                    "WatchTower15 API: the answer is not a JSON object",
                    new ApiException.Details()
                            .statusCode(answer.response().status())
                            .responseInfo(answer.info()));
        }
        return value.asObject();
    }

    private Sender.Request rawRequest(String method, String path, Map<String, ?> params) {
        String verb = method.toUpperCase(java.util.Locale.ROOT);
        if (!REQUEST_METHODS.contains(verb)) {
            throw new ConfigurationException(
                    "method must be one of GET, POST, PUT, PATCH and DELETE, not " + method);
        }
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        boolean control = path.chars().anyMatch(c -> c < 0x20 || c == 0x7f);
        if (path.isEmpty()
                || path.charAt(0) != '/'
                || path.contains("://")
                || path.contains("..")
                || path.contains("?")
                || path.contains("#")
                || lower.contains("%2e")
                || lower.contains("%2f")
                || control) {
            throw new ConfigurationException(
                    "path must be a path under /v1 that starts with \"/\" and holds no scheme, \"..\", "
                            + "\"?\", \"#\", encoded dots or slashes, or control characters");
        }
        Map<String, Object> rest = new java.util.LinkedHashMap<>(params);
        StringBuilder filled = new StringBuilder();
        java.util.regex.Matcher m = PLACEHOLDER.matcher(path);
        int last = 0;
        while (m.find()) {
            String name = m.group(1);
            Object value = rest.get(name);
            boolean usable =
                    value instanceof String s
                            ? !s.isEmpty()
                            : value instanceof Integer
                                    || value instanceof Long
                                    || value instanceof Short;
            if (!usable) {
                throw new ConfigurationException(
                        "path has the placeholder {"
                                + name
                                + "}, which has no value in params (a string or an integer)");
            }
            rest.remove(name);
            filled.append(path, last, m.start()).append(Query.encode(String.valueOf(value)));
            last = m.end();
        }
        filled.append(path.substring(last));
        if (filled.indexOf("{") >= 0 || filled.indexOf("}") >= 0) {
            throw new ConfigurationException("path has a placeholder that cannot be filled");
        }
        String url = config.apiUrl() + filled;
        byte[] body = null;
        Map<String, String> headers = Map.of();
        if (verb.equals("GET") || verb.equals("DELETE")) {
            Query query = new Query();
            rest.forEach(query::put);
            if (!query.isEmpty()) {
                url = url + "?" + query;
            }
        } else if (!rest.isEmpty()) {
            body = bodyOf(rest);
            headers = Map.of("Content-Type", "application/json");
        }
        Sender.Policy policy =
                switch (verb) {
                    case "GET" -> Sender.Policy.READ;
                    case "PATCH" -> Sender.Policy.CONNECT_ONLY;
                    default -> Sender.Policy.IDEMPOTENT_WRITE;
                };
        return new Sender.Request(
                ErrorMapper.V1,
                Sender.Credential.API,
                "request:" + verb + " " + path,
                verb,
                url,
                policy,
                body,
                headers,
                true);
    }

    private static byte[] bodyOf(Map<String, Object> members) {
        StringWriter out = new StringWriter();
        try (JacksonWriter w = new JacksonWriter(Json.generator(out))) {
            writeValue(w, members);
        } catch (java.io.IOException e) {
            throw new ConfigurationException("the request body cannot be written");
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void writeValue(
            com.watchtower15.internal.json.JsonWriter w, @Nullable Object v) {
        if (v == null) {
            w.nullValue();
        } else if (v instanceof String s) {
            w.stringValue(s);
        } else if (v instanceof Boolean b) {
            w.booleanValue(b);
        } else if (v instanceof Double || v instanceof Float) {
            w.doubleValue(((Number) v).doubleValue());
        } else if (v instanceof Number n) {
            w.longValue(n.longValue());
        } else if (v instanceof Instant i) {
            w.stringValue(i.toString());
        } else if (v instanceof com.watchtower15.internal.json.OpenEnum e) {
            w.stringValue(e.value());
        } else if (v instanceof JsonValue j) {
            w.jsonValue(j);
        } else if (v instanceof Map<?, ?> map) {
            w.beginObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                w.name(String.valueOf(entry.getKey()));
                writeValue(w, entry.getValue());
            }
            w.endObject();
        } else if (v instanceof Iterable<?> list) {
            w.beginArray();
            for (Object item : list) {
                writeValue(w, item);
            }
            w.endArray();
        } else {
            throw new ConfigurationException(
                    "a request value must be a string, a number, a boolean, an instant, a JSON value, a map or a list");
        }
    }

    /** The request a table row, its path values and its params make. */
    Sender.Request request(OperationSpec spec, String[] path, @Nullable OperationParams params) {
        String url = config.apiUrl() + resolvePath(spec, path);
        Query query = new Query();
        if (params != null) {
            params.writeQuery(query);
        }
        if (!query.isEmpty()) {
            url = url + "?" + query;
        }
        byte[] body = null;
        Map<String, String> headers = Map.of();
        if (!spec.bodyNames().isEmpty() || (params != null && params.hasBody())) {
            body = bodyOf(params);
            headers = Map.of("Content-Type", "application/json");
        }
        return new Sender.Request(
                ErrorMapper.V1,
                Sender.Credential.API,
                spec.id(),
                spec.method(),
                url,
                Sender.Policy.of(spec.retryPolicy()),
                body,
                headers,
                spec.successStatus() == 204 && spec.shape().equals("empty"));
    }

    private static String resolvePath(OperationSpec spec, String[] values) {
        String path = spec.path();
        List<String> names = spec.pathNames();
        for (int i = 0; i < names.size(); i++) {
            String value = i < values.length ? values[i] : "";
            if (value.isEmpty()) {
                throw new ConfigurationException(
                        "the path argument "
                                + names.get(i)
                                + " of "
                                + spec.id()
                                + " must not be empty");
            }
            path = path.replace("{" + names.get(i) + "}", Query.encode(value));
        }
        return path;
    }

    private static byte[] bodyOf(@Nullable OperationParams params) {
        if (params == null) {
            return "{}".getBytes(StandardCharsets.UTF_8);
        }
        StringWriter out = new StringWriter();
        try (JacksonWriter w = new JacksonWriter(Json.generator(out))) {
            params.writeBody(w);
        } catch (java.io.IOException e) {
            throw new ConfigurationException("the request body cannot be written");
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static <T> T data(OperationSpec spec, Sender.Answer answer, Codec<T> codec) {
        T value = Json.readEnvelope(answer.response().body(), codec).data();
        if (value == null) {
            throw new UnexpectedResponseException(
                    "WatchTower15 API: the answer of " + spec.id() + " has no data",
                    new ApiException.Details()
                            .statusCode(answer.response().status())
                            .operation(spec.id())
                            .responseInfo(answer.info()));
        }
        return value;
    }

    private <T> Page<T> pageOf(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options,
            Sender.Answer answer) {
        Json.Envelope<List<T>> envelope =
                Json.readEnvelope(answer.response().body(), Codecs.list(item));
        List<T> items = envelope.data() == null ? List.of() : envelope.data();
        OperationParams base = params != null ? params : new PagingOnly();
        Page.Source<T> source =
                new Page.Source<>() {
                    @Override
                    public void pace() {
                        OperationRunner.this.pace(spec, answer.info(), options);
                    }

                    @Override
                    public Page<T> byCursor(String cursor) {
                        return page(spec, path, base.withCursor(cursor), item, options);
                    }

                    @Override
                    public Page<T> byPage(long page) {
                        return page(spec, path, base.withPage(page), item, options);
                    }
                };
        return new Page<>(
                items,
                envelope.meta(),
                envelope.total(),
                envelope.currentPage(),
                envelope.perPage(),
                envelope.lastPage(),
                envelope.nextCursor(),
                source);
    }

    /** Before the next page: wait for the reset when it is near, else throw without sending. */
    void pace(OperationSpec spec, ResponseInfo info, @Nullable RequestOptions options) {
        Duration wait = paceWait(spec, info, options);
        if (wait.isZero()) {
            return;
        }
        try {
            config.clock().sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new com.watchtower15.errors.ApiConnectionException(
                    "the call was interrupted while it waited for the rate limit",
                    e,
                    false,
                    false,
                    false);
        }
    }

    /** How long to wait before the next page; throws when the reset is beyond the call's cap. */
    Duration paceWait(OperationSpec spec, ResponseInfo info, @Nullable RequestOptions options) {
        com.watchtower15.RateLimit limit = info.rateLimit().orElse(null);
        if (limit == null || limit.remaining().orElse(1) > 0 || limit.resetsAt().isEmpty()) {
            return Duration.ZERO;
        }
        Instant now = config.clock().now();
        Duration wait = Duration.between(now, limit.resetsAt().get());
        if (wait.isNegative() || wait.isZero()) {
            return Duration.ZERO;
        }
        Duration cap =
                options != null && options.maxRetryWait() != null
                        ? options.maxRetryWait()
                        : config.maxRetryWait();
        if (wait.compareTo(cap) <= 0) {
            return wait;
        }
        long seconds = (wait.toMillis() + 999) / 1000;
        throw new RateLimitException(
                "WatchTower15 API: the rate limit is spent for another "
                        + seconds
                        + " seconds, longer than the "
                        + cap.toSeconds()
                        + " the call waits; the next page was not requested",
                new ApiException.Details()
                        .statusCode(429)
                        .errorCode("rate_limited")
                        .operation(spec.id())
                        .headers(info.headers())
                        .retryAfter(Duration.ofSeconds(seconds))
                        .responseInfo(info));
    }

    /** The params of a paged call that was made with none. */
    private static final class PagingOnly implements OperationParams {
        private final @Nullable Long page;
        private final @Nullable String cursor;

        PagingOnly() {
            this(null, null);
        }

        private PagingOnly(@Nullable Long page, @Nullable String cursor) {
            this.page = page;
            this.cursor = cursor;
        }

        @Override
        public void writeQuery(QueryWriter query) {
            query.put("page", page);
            query.put("cursor", cursor);
        }

        @Override
        public boolean hasBody() {
            return false;
        }

        @Override
        public void writeBody(com.watchtower15.internal.json.JsonWriter out) {
            out.beginObject();
            out.endObject();
        }

        @Override
        public OperationParams withPage(long next) {
            return new PagingOnly(next, null);
        }

        @Override
        public OperationParams withCursor(String next) {
            return new PagingOnly(null, next);
        }
    }

    /** As send, with the status, headers and request id. */
    public <T> RawResponse<T> sendRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        Sender.Answer answer = sender.execute(request(spec, path, params), options);
        return RawResponse.of(data(spec, answer, codec), answer.info());
    }

    /** As page, with the status, headers and request id. */
    public <T> RawResponse<Page<T>> pageRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        Sender.Answer answer = sender.execute(request(spec, path, params), options);
        return RawResponse.of(pageOf(spec, path, params, item, options, answer), answer.info());
    }

    /** As sendEmpty, with the status, headers and request id. */
    public RawResponse<Void> sendEmptyRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        return RawResponse.empty(sender.execute(request(spec, path, params), options).info());
    }

    /** As send, on the async surface. */
    public <T> CompletableFuture<T> sendAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options).thenApply(a -> data(spec, a, codec));
    }

    /** As page, on the async surface. */
    public <T> CompletableFuture<AsyncPage<T>> pageAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options)
                .thenApply(a -> asyncPageOf(spec, path, params, item, options, a));
    }

    /** As sendEmpty, on the async surface. */
    public CompletableFuture<Void> sendEmptyAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options).thenApply(a -> null);
    }

    /** As sendRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<T>> sendRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options)
                .thenApply(a -> RawResponse.of(data(spec, a, codec), a.info()));
    }

    /** As pageRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<AsyncPage<T>>> pageRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options)
                .thenApply(a ->
                        RawResponse.of(
                                asyncPageOf(spec, path, params, item, options, a), a.info()));
    }

    /** As sendEmptyRaw, on the async surface. */
    public CompletableFuture<RawResponse<Void>> sendEmptyRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        return call(spec, path, params, options).thenApply(a -> RawResponse.empty(a.info()));
    }

    private CompletableFuture<Sender.Answer> call(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        try {
            return sender.executeAsync(request(spec, path, params), options);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private <T> AsyncPage<T> asyncPageOf(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options,
            Sender.Answer answer) {
        Json.Envelope<List<T>> envelope =
                Json.readEnvelope(answer.response().body(), Codecs.list(item));
        List<T> items = envelope.data() == null ? List.of() : envelope.data();
        OperationParams base = params != null ? params : new PagingOnly();
        AsyncPage.Source<T> source =
                new AsyncPage.Source<>() {
                    @Override
                    public CompletableFuture<Void> pace() {
                        try {
                            Duration wait = paceWait(spec, answer.info(), options);
                            return wait.isZero()
                                    ? CompletableFuture.completedFuture(null)
                                    : config.clock().delay(wait);
                        } catch (RuntimeException e) {
                            return CompletableFuture.failedFuture(e);
                        }
                    }

                    @Override
                    public CompletableFuture<AsyncPage<T>> byCursor(String cursor) {
                        return pageAsync(spec, path, base.withCursor(cursor), item, options);
                    }

                    @Override
                    public CompletableFuture<AsyncPage<T>> byPage(long page) {
                        return pageAsync(spec, path, base.withPage(page), item, options);
                    }
                };
        return new AsyncPage<>(
                items,
                envelope.meta(),
                envelope.total(),
                envelope.currentPage(),
                envelope.perPage(),
                envelope.lastPage(),
                envelope.nextCursor(),
                source);
    }
}
