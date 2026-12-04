package com.watchtower15.testing;

import com.watchtower15.CredentialFormat;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;

/** A transport that answers from a queue and records what it was sent, the credentials masked. */
public final class MockTransport implements HttpTransport {
    private final ReentrantLock lock = new ReentrantLock();
    private final Deque<Object> queue = new ArrayDeque<>();
    private final List<Recorded> recorded = new ArrayList<>();

    /** A mock with nothing queued. */
    public MockTransport() {}

    /**
     * An answer whose body is <code>{"data": …}</code>, over a generated model's <code>toJson()
     * </code>.
     */
    public static TransportResponse envelope(int status, com.watchtower15.JsonValue data) {
        return envelope(status, data.toJsonString());
    }

    /** A 200 page-list answer: the items, the page's number and the last page's. */
    public static TransportResponse page(
            long current, long last, com.watchtower15.JsonValue... items) {
        StringBuilder out = new StringBuilder("{\"data\":[");
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(items[i].toJsonString());
        }
        out.append("],\"current_page\":")
                .append(current)
                .append(",\"per_page\":")
                .append(Math.max(1, items.length))
                .append(",\"last_page\":")
                .append(last)
                .append(",\"total\":")
                .append(items.length)
                .append('}');
        return json(200, out.toString());
    }

    /** An answer with a JSON body. */
    public static TransportResponse json(int status, String jsonText) {
        return answer(status, "application/json", jsonText);
    }

    /** An answer with a problem document as its body. */
    public static TransportResponse problem(int status, String jsonText) {
        return answer(status, "application/problem+json", jsonText);
    }

    /** A success answer whose body is the API's envelope around the data JSON. */
    public static TransportResponse envelope(int status, String dataJson) {
        return json(status, "{\"data\":" + dataJson + "}");
    }

    /** An answer of any status, headers and body. */
    public static TransportResponse answer(
            int status, Map<String, List<String>> headers, String body) {
        return new TransportResponse(status, headers, body.getBytes(StandardCharsets.UTF_8));
    }

    private static TransportResponse answer(int status, String contentType, String body) {
        return answer(status, Map.of("content-type", List.of(contentType)), body);
    }

    /** Queues answers, used in order. */
    public MockTransport enqueue(TransportResponse... answers) {
        lock.lock();
        try {
            Collections.addAll(queue, (Object[]) answers);
        } finally {
            lock.unlock();
        }
        return this;
    }

    /** Queues a failure to connect or to read. */
    public MockTransport enqueueFailure(ApiConnectionException failure) {
        lock.lock();
        try {
            queue.add(failure);
        } finally {
            lock.unlock();
        }
        return this;
    }

    /** The requests sent, in order, with <code>Authorization</code> masked. */
    public List<Recorded> requests() {
        lock.lock();
        try {
            return List.copyOf(recorded);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public TransportResponse execute(TransportRequest request, TransportOptions options) {
        Object next;
        lock.lock();
        try {
            recorded.add(Recorded.of(request));
            next = queue.poll();
        } finally {
            lock.unlock();
        }
        if (next == null) {
            throw new AssertionError("the mock transport has no answer queued for " + request);
        }
        if (next instanceof ApiConnectionException failure) {
            throw failure;
        }
        return (TransportResponse) next;
    }

    @Override
    public CompletableFuture<TransportResponse> executeAsync(
            TransportRequest request, TransportOptions options) {
        try {
            return CompletableFuture.completedFuture(execute(request, options));
        } catch (ApiConnectionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** One request as the mock recorded it. */
    public static final class Recorded {
        private final String method;
        private final String url;
        private final Map<String, List<String>> headers;
        private final String body;

        private Recorded(
                String method, String url, Map<String, List<String>> headers, String body) {
            this.method = method;
            this.url = url;
            this.headers = headers;
            this.body = body;
        }

        static Recorded of(TransportRequest request) {
            Map<String, List<String>> masked = new LinkedHashMap<>();
            request.headers()
                    .forEach((name, values) -> {
                        List<String> shown = new ArrayList<>();
                        for (String v : values) {
                            shown.add(
                                    name.equalsIgnoreCase("authorization")
                                            ? maskAuthorization(v)
                                            : v);
                        }
                        masked.put(name, shown);
                    });
            byte @Nullable [] bytes = request.body();
            return new Recorded(
                    request.method(), request.url(), masked, bytes == null ? "" : text(bytes));
        }

        /** The body as text; a gzip body (an ingest push sends one) is shown decompressed. */
        private static String text(byte[] bytes) {
            if (bytes.length > 2 && (bytes[0] & 0xff) == 0x1f && (bytes[1] & 0xff) == 0x8b) {
                try (java.util.zip.GZIPInputStream in =
                        new java.util.zip.GZIPInputStream(
                                new java.io.ByteArrayInputStream(bytes))) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    return "<a body that is gzip in name only>";
                }
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }

        private static String maskAuthorization(String value) {
            String prefix = value.startsWith("Bearer ") ? "Bearer " : "";
            return prefix + CredentialFormat.mask(value.substring(prefix.length()));
        }

        /** The method. */
        public String method() {
            return method;
        }

        /** The URL. */
        public String url() {
            return url;
        }

        /** The headers, <code>Authorization</code> masked. */
        public Map<String, List<String>> headers() {
            return headers;
        }

        /** The body as text, empty when there was none; a gzip body is shown decompressed. */
        public String body() {
            return body;
        }

        @Override
        public String toString() {
            return method + " " + url;
        }
    }
}
