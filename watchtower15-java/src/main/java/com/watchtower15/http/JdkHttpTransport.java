package com.watchtower15.http;

import com.watchtower15.errors.ApiConnectionException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import org.jspecify.annotations.Nullable;

/**
 * The default transport over <code>java.net.http.HttpClient</code>: no redirect, the JDK's TLS
 * verification, HTTP/2 when offered, the call's timeout covering the body, answers capped, and at
 * most four <code>HttpClient</code>s, one per connect timeout.
 */
public final class JdkHttpTransport implements HttpTransport {
    private static final int MAX_CLIENTS = 4;
    private static final Set<String> RESTRICTED =
            Set.of("host", "content-length", "connection", "expect", "upgrade");

    private final @Nullable SSLContext sslContext;
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<Duration, HttpClient> clients = new LinkedHashMap<>();
    private final AtomicInteger madeForCall = new AtomicInteger();
    private final AtomicInteger releasedForCall = new AtomicInteger();
    private final AtomicInteger closedForCall = new AtomicInteger();

    /** A transport with the JDK's default trust and a 2 second default connect timeout. */
    public JdkHttpTransport() {
        this(null, Duration.ofSeconds(2));
    }

    private JdkHttpTransport(@Nullable SSLContext sslContext, Duration defaultConnectTimeout) {
        this.sslContext = sslContext;
        clients.put(defaultConnectTimeout, newClient(defaultConnectTimeout));
    }

    /**
     * A transport that trusts what the given context trusts, for a private CA; never "trust all".
     */
    public static JdkHttpTransport withSslContext(SSLContext sslContext) {
        return new JdkHttpTransport(sslContext, Duration.ofSeconds(2));
    }

    private HttpClient newClient(Duration connectTimeout) {
        HttpClient.Builder b =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .version(HttpClient.Version.HTTP_2)
                        .connectTimeout(connectTimeout);
        if (sslContext != null) {
            b.sslContext(sslContext);
        }
        return b.build();
    }

    /** The clients the transport holds: at most four. */
    int clientCount() {
        lock.lock();
        try {
            return clients.size();
        } finally {
            lock.unlock();
        }
    }

    /** The clients made for one call beyond the four. */
    int madeForCall() {
        return madeForCall.get();
    }

    /** Those of them released after their call. */
    int releasedForCall() {
        return releasedForCall.get();
    }

    /** Those of them closed on release (JDK 21 and later). */
    int closedForCall() {
        return closedForCall.get();
    }

    private HttpClient clientFor(Duration connectTimeout, boolean[] forCall) {
        lock.lock();
        try {
            HttpClient held = clients.get(connectTimeout);
            if (held != null) {
                return held;
            }
            if (clients.size() < MAX_CLIENTS) {
                HttpClient made = newClient(connectTimeout);
                clients.put(connectTimeout, made);
                return made;
            }
        } finally {
            lock.unlock();
        }
        forCall[0] = true;
        madeForCall.incrementAndGet();
        return newClient(connectTimeout);
    }

    private void release(HttpClient client) {
        releasedForCall.incrementAndGet();
        if (client instanceof AutoCloseable closeable) {
            try {
                closeable.close();
                closedForCall.incrementAndGet();
            } catch (Exception e) {
                // a client that will not close is left unreferenced, as on 17
            }
        }
    }

    @Override
    public TransportResponse execute(TransportRequest request, TransportOptions options)
            throws ApiConnectionException {
        try {
            return executeAsync(request, options).join();
        } catch (CompletionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ApiConnectionException ace) {
                throw ace;
            }
            throw e;
        }
    }

    @Override
    @SuppressWarnings(
            "FutureReturnValueIgnored") // the result future is the returned one; the chained stages
    // only complete it
    public CompletableFuture<TransportResponse> executeAsync(
            TransportRequest request, TransportOptions options) {
        boolean[] forCall = {false};
        HttpClient client = clientFor(options.connectTimeout(), forCall);
        CompletableFuture<TransportResponse> result = new CompletableFuture<>();
        CompletableFuture<HttpResponse<byte[]>> underlying;
        try {
            underlying =
                    client.sendAsync(
                            toJdk(request),
                            info -> new CappedSubscriber(options.maxResponseBytes()));
        } catch (RuntimeException e) {
            if (forCall[0]) {
                release(client);
            }
            result.completeExceptionally(
                    new ApiConnectionException(
                            "the request could not be made: " + e.getClass().getSimpleName(),
                            null,
                            false,
                            false,
                            false));
            return result;
        }
        Executor delayed =
                CompletableFuture.delayedExecutor(
                        options.timeout().toNanos(), TimeUnit.NANOSECONDS);
        CompletableFuture<Void> timer =
                CompletableFuture.runAsync(
                        () -> {
                            if (result.completeExceptionally(
                                    new ApiConnectionException(
                                            "the call timed out after "
                                                    + options.timeout().toMillis()
                                                    + " ms",
                                            null,
                                            true,
                                            true,
                                            false))) {
                                underlying.cancel(true);
                            }
                        },
                        delayed);
        underlying.whenComplete((response, error) -> {
            timer.cancel(false);
            if (forCall[0]) {
                release(client);
            }
            if (error != null) {
                result.completeExceptionally(translate(error));
            } else {
                result.complete(
                        new TransportResponse(
                                response.statusCode(), response.headers().map(), response.body()));
            }
        });
        return result;
    }

    private static HttpRequest toJdk(TransportRequest request) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(request.url()));
        request.headers()
                .forEach((name, values) -> {
                    if (!RESTRICTED.contains(name.toLowerCase(Locale.ROOT))) {
                        values.forEach(v -> b.header(name, v));
                    }
                });
        byte[] body = request.body();
        b.method(
                request.method(),
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        return b.build();
    }

    private static Throwable translate(Throwable error) {
        Throwable cause =
                error instanceof CompletionException && error.getCause() != null
                        ? error.getCause()
                        : error;
        if (cause instanceof ApiConnectionException) {
            return cause;
        }
        // The JDK client wraps what it gave up on in an IOException("Too many retries").
        if (cause instanceof IOException wrapper
                && wrapper.getCause() != null
                && "Too many retries".equals(wrapper.getMessage())) {
            cause = wrapper.getCause();
        }
        if (cause instanceof HttpConnectTimeoutException) {
            return new ApiConnectionException(
                    "the connection timed out", cause, false, true, false);
        }
        if (cause instanceof HttpTimeoutException) {
            return new ApiConnectionException("the call timed out", cause, true, true, false);
        }
        if (cause instanceof ConnectException) {
            return new ApiConnectionException(
                    "the connection failed: " + cause.getClass().getSimpleName(),
                    cause,
                    false,
                    false,
                    false);
        }
        if (cause instanceof SSLException) {
            return new ApiConnectionException(
                    "the TLS handshake failed: " + cause.getClass().getSimpleName(),
                    cause,
                    false,
                    false,
                    false);
        }
        if (cause instanceof java.util.concurrent.CancellationException) {
            return new ApiConnectionException("the call was cancelled", cause, true, false, false);
        }
        if (cause instanceof IOException) {
            return new ApiConnectionException(
                    "no answer came: " + cause.getClass().getSimpleName(),
                    cause,
                    true,
                    false,
                    false);
        }
        return new ApiConnectionException(
                "no answer came: " + cause.getClass().getSimpleName(), cause, true, false, false);
    }

    /** Collects a body and stops, cancelling the exchange, at the cap. */
    private static final class CappedSubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final long cap;
        private final CompletableFuture<byte[]> future = new CompletableFuture<>();
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private Flow.@Nullable Subscription subscription;
        private long seen;

        CappedSubscriber(long cap) {
            this.cap = cap;
        }

        @Override
        public CompletableFuture<byte[]> getBody() {
            return future;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            for (ByteBuffer buffer : items) {
                seen += buffer.remaining();
                if (seen > cap) {
                    Flow.Subscription s = subscription;
                    if (s != null) {
                        s.cancel();
                    }
                    future.completeExceptionally(
                            new ApiConnectionException(
                                    "the answer is larger than " + cap + " bytes",
                                    null,
                                    true,
                                    false,
                                    true));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                out.write(chunk, 0, chunk.length);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            future.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            future.complete(out.toByteArray());
        }
    }
}
