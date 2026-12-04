package com.watchtower15.testing;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.internal.ClientConfig;
import com.watchtower15.internal.Credentials;
import com.watchtower15.internal.OperationRunner;
import com.watchtower15.internal.OperationTransport;
import com.watchtower15.internal.WatchTower15ClientImpl;
import com.watchtower15.internal.generated.House;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.GZIPInputStream;
import org.jspecify.annotations.Nullable;

/**
 * A client for a test: the whole surface, answering from what the test queued by operation id (
 * <code>request:&lt;METHOD&gt; &lt;path&gt;</code> for <code>request()</code>), recording every
 * call. A call with nothing queued for its operation fails with an AssertionError naming it, so a
 * test never reaches the network by mistake.
 */
public final class FakeClient extends WatchTower15ClientImpl {
    private final Fake fake;

    /** A client with nothing queued. */
    public FakeClient() {
        this(new Fake());
    }

    private FakeClient(Fake fake) {
        super(fake.config(), new OperationRunner(fake.config()));
        this.fake = fake;
    }

    /** Queues answers for an operation; each call takes the next one. */
    public FakeClient queue(String operation, TransportResponse... answers) {
        fake.queue(operation, (Object[]) answers);
        return this;
    }

    /**
     * Queues a 200 answer whose <code>data</code> is the value (a model's <code>toJson()</code>).
     */
    public FakeClient queueData(String operation, JsonValue data) {
        return queue(operation, MockTransport.envelope(200, data));
    }

    /** Queues a 204 answer. */
    public FakeClient queueEmpty(String operation) {
        return queue(operation, MockTransport.answer(204, Map.of(), ""));
    }

    /** Queues a problem+json answer. */
    public FakeClient queueProblem(String operation, int status, String code, String detail) {
        return queue(
                operation,
                MockTransport.problem(
                        status,
                        "{\"status\":"
                                + status
                                + ",\"code\":"
                                + JsonValue.of(code).toJsonString()
                                + ",\"detail\":"
                                + JsonValue.of(detail).toJsonString()
                                + "}"));
    }

    /** Queues a connection failure. */
    public FakeClient queueFailure(String operation, ApiConnectionException failure) {
        fake.queue(operation, failure);
        return this;
    }

    /** What the client was asked, in order. */
    public List<Call> calls() {
        return fake.calls();
    }

    /** Fails unless the operation was called at least once. */
    public void assertCalled(String operation) {
        if (fake.count(operation) == 0) {
            throw new AssertionError("expected a call of " + operation + ", it was never called");
        }
    }

    /** Fails unless the operation was called exactly that many times. */
    public void assertCalled(String operation, int times) {
        int count = fake.count(operation);
        if (count != times) {
            throw new AssertionError(
                    "expected " + times + " call(s) of " + operation + ", it was called " + count);
        }
    }

    /** Fails if the operation was called. */
    public void assertNotCalled(String operation) {
        int count = fake.count(operation);
        if (count != 0) {
            throw new AssertionError(
                    "expected no call of " + operation + ", it was called " + count + " time(s)");
        }
    }

    /**
     * The points pushed through <code>ingest().metrics()</code>, as sent on the wire. A push with
     * nothing queued for it is answered as accepted, as PHP's fake does.
     */
    public List<JsonObject> pushedPoints() {
        return fake.pushed("points");
    }

    /** The lines pushed through <code>ingest().logs()</code>, as sent on the wire. */
    public List<JsonObject> pushedLines() {
        return fake.pushed("lines");
    }

    /** Fails unless something was pushed, points or lines. */
    public void assertPushed() {
        if (pushedPoints().isEmpty() && pushedLines().isEmpty()) {
            throw new AssertionError("expected a push of points or lines, nothing was pushed");
        }
    }

    /** One call the fake received. */
    public static final class Call {
        private final String operation;
        private final String method;
        private final String url;
        private final String body;

        Call(String operation, String method, String url, String body) {
            this.operation = operation;
            this.method = method;
            this.url = url;
            this.body = body;
        }

        /** The operation id. */
        public String operation() {
            return operation;
        }

        /** The HTTP method. */
        public String method() {
            return method;
        }

        /** The URL, query included. */
        public String url() {
            return url;
        }

        /** The body, empty when there was none. */
        public String body() {
            return body;
        }

        @Override
        public String toString() {
            return operation + " " + method + " " + url;
        }
    }

    private static final class Fake implements OperationTransport {
        private final ReentrantLock lock = new ReentrantLock();
        private final Map<String, Deque<Object>> queues = new HashMap<>();
        private final List<Call> calls = new ArrayList<>();
        private final Map<String, List<JsonObject>> pushes = new HashMap<>();
        private int batches;
        private final ClientConfig config =
                new ClientConfig(
                        new Credentials("wt15ak_fake", "wt15ms_fake", "wt15ls_fake"),
                        "https://api.fake.watchtower15.test/v1",
                        "https://ingest.fake.watchtower15.test",
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(2),
                        0,
                        Duration.ofSeconds(60),
                        "watchtower15-java-fake",
                        new FakeClock(),
                        this);

        ClientConfig config() {
            return config;
        }

        void queue(String operation, Object... answers) {
            lock.lock();
            try {
                Deque<Object> q = queues.computeIfAbsent(operation, k -> new ArrayDeque<>());
                for (Object answer : answers) {
                    q.add(answer);
                }
            } finally {
                lock.unlock();
            }
        }

        List<JsonObject> pushed(String key) {
            lock.lock();
            try {
                return List.copyOf(pushes.getOrDefault(key, List.of()));
            } finally {
                lock.unlock();
            }
        }

        private @Nullable TransportResponse synthesize(String operation, TransportRequest request) {
            String key =
                    operation.equals("metricSources.ingest")
                            ? "points"
                            : operation.equals("logSources.ingest") ? "lines" : null;
            if (key == null) {
                return null;
            }
            byte[] body = request.body();
            JsonObject envelope =
                    JsonValue.parse(unzip(body == null ? new byte[0] : body)).asObject();
            List<JsonValue> items = envelope.get(key).asArray().items();
            lock.lock();
            try {
                List<JsonObject> kept = pushes.computeIfAbsent(key, k -> new ArrayList<>());
                for (JsonValue item : items) {
                    kept.add(item.asObject());
                }
                batches++;
            } finally {
                lock.unlock();
            }
            StringBuilder data =
                    new StringBuilder("{\"accepted\":true,\"batch_id\":\"fake-batch-")
                            .append(batches)
                            .append("\",\"")
                            .append(key)
                            .append("\":")
                            .append(items.size());
            if (key.equals("points")) {
                data.append(",\"rejected\":{");
                boolean first = true;
                for (String reason : House.INGEST_REJECTION_REASONS) {
                    data.append(first ? "" : ",").append('"').append(reason).append("\":0");
                    first = false;
                }
                data.append('}');
            }
            data.append('}');
            return MockTransport.json(
                    200,
                    "{\"status\":\"success\",\"status_code\":200,\"data\":"
                            + data
                            + ",\"request_id\":\"fake-request\",\"timestamp\":0}");
        }

        private static String unzip(byte[] body) {
            try {
                if (body.length > 2 && (body[0] & 0xff) == 0x1f && (body[1] & 0xff) == 0x8b) {
                    try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                }
            } catch (IOException e) {
                throw new AssertionError("the FakeClient cannot read a pushed batch", e);
            }
            return new String(body, StandardCharsets.UTF_8);
        }

        List<Call> calls() {
            lock.lock();
            try {
                return List.copyOf(calls);
            } finally {
                lock.unlock();
            }
        }

        int count(String operation) {
            int n = 0;
            for (Call c : calls()) {
                if (c.operation.equals(operation)) {
                    n++;
                }
            }
            return n;
        }

        @Override
        public TransportResponse execute(
                String operation, TransportRequest request, TransportOptions options) {
            Object next;
            lock.lock();
            try {
                byte[] body = request.body();
                calls.add(
                        new Call(
                                operation,
                                request.method(),
                                request.url(),
                                body == null ? "" : new String(body, StandardCharsets.UTF_8)));
                Deque<Object> q = queues.get(operation);
                next = q == null ? null : q.poll();
            } finally {
                lock.unlock();
            }
            if (next == null) {
                TransportResponse made = synthesize(operation, request);
                if (made != null) {
                    return made;
                }
                throw new AssertionError(
                        "the FakeClient has nothing queued for "
                                + operation
                                + ": queue an answer first");
            }
            if (next instanceof ApiConnectionException failure) {
                throw failure;
            }
            return (TransportResponse) next;
        }

        @Override
        public CompletableFuture<TransportResponse> executeAsync(
                String operation, TransportRequest request, TransportOptions options) {
            try {
                return CompletableFuture.completedFuture(execute(operation, request, options));
            } catch (ApiConnectionException e) {
                return CompletableFuture.failedFuture(e);
            }
        }

        @Override
        public TransportResponse execute(TransportRequest request, TransportOptions options) {
            throw new AssertionError("the FakeClient answers by operation");
        }

        @Override
        public CompletableFuture<TransportResponse> executeAsync(
                TransportRequest request, TransportOptions options) {
            throw new AssertionError("the FakeClient answers by operation");
        }
    }
}
