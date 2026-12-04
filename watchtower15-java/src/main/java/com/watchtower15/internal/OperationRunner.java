package com.watchtower15.internal;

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

    /** A runner over a client's configuration. */
    public OperationRunner(ClientConfig config) {
        this.config = config;
        this.sender = new Sender(config);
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
        throw new UnsupportedOperationException();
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
        com.watchtower15.RateLimit limit = info.rateLimit().orElse(null);
        if (limit == null || limit.remaining().orElse(1) > 0 || limit.resetsAt().isEmpty()) {
            return;
        }
        Instant now = config.clock().now();
        Duration wait = Duration.between(now, limit.resetsAt().get());
        if (wait.isNegative() || wait.isZero()) {
            return;
        }
        Duration cap =
                options != null && options.maxRetryWait() != null
                        ? options.maxRetryWait()
                        : config.maxRetryWait();
        if (wait.compareTo(cap) <= 0) {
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
            return;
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
        throw new UnsupportedOperationException();
    }

    /** As page, with the status, headers and request id. */
    public <T> RawResponse<Page<T>> pageRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmpty, with the status, headers and request id. */
    public RawResponse<Void> sendEmptyRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As send, on the async surface. */
    public <T> CompletableFuture<T> sendAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As page, on the async surface. */
    public <T> CompletableFuture<AsyncPage<T>> pageAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmpty, on the async surface. */
    public CompletableFuture<Void> sendEmptyAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<T>> sendRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As pageRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<AsyncPage<T>>> pageRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmptyRaw, on the async surface. */
    public CompletableFuture<RawResponse<Void>> sendEmptyRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }
}
