package com.watchtower15.it;

import static org.junit.jupiter.api.Assertions.fail;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.JdkHttpTransport;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.ingest.IngestResult;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * What the live suite shares: the environment SDK 10's script mints, one transport that trusts the
 * stack's CA (nothing JVM-wide changes), the busy helper and a reflective call by operation name.
 */
final class Live {
    static final String ZERO_UUID = "00000000-0000-4000-8000-000000000000";
    static final String STREAM = "sdk-it-java";

    private static final RecordingTransport TRANSPORT = new RecordingTransport(newTransport());

    private Live() {}

    static String env(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) {
            return fail(
                    name + " is not set: this suite runs only through make sdk-integration-tests");
        }
        return v;
    }

    static String run() {
        String v = System.getenv("WT15_IT_RUN");
        return v == null || v.isBlank() ? "local" : v;
    }

    static RecordingTransport transport() {
        return TRANSPORT;
    }

    static WatchTower15Client client() {
        return WatchTower15Client.builder().fromEnv().transport(TRANSPORT).build();
    }

    static WatchTower15Client clientWithKey(String apiKey) {
        return WatchTower15Client.builder().apiKey(apiKey).fromEnv().transport(TRANSPORT).build();
    }

    private static HttpTransport newTransport() {
        String file = System.getenv("WT15_IT_CA_FILE");
        if (file == null || file.isBlank()) {
            return new JdkHttpTransport();
        }
        try {
            KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null, null);
            try (InputStream in = Files.newInputStream(Path.of(file))) {
                int i = 0;
                for (Certificate c :
                        CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                    store.setCertificateEntry("wt15-it-" + i++, c);
                }
            }
            TrustManagerFactory trust =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trust.getTrustManagers(), null);
            return JdkHttpTransport.withSslContext(context);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("WT15_IT_CA_FILE cannot be trusted: " + e, e);
        }
    }

    /** A transport that keeps the last answer's body and the last request's headers. */
    static final class RecordingTransport implements HttpTransport {
        private final HttpTransport next;
        private volatile byte[] body = new byte[0];
        private volatile Map<String, List<String>> headers = Map.of();

        RecordingTransport(HttpTransport next) {
            this.next = next;
        }

        @Override
        public TransportResponse execute(TransportRequest request, TransportOptions options) {
            headers = request.headers();
            TransportResponse response = next.execute(request, options);
            body = response.body();
            return response;
        }

        @Override
        public CompletableFuture<TransportResponse> executeAsync(
                TransportRequest request, TransportOptions options) {
            headers = request.headers();
            return next.executeAsync(request, options)
                    .thenApply(response -> {
                        body = response.body();
                        return response;
                    });
        }

        String lastBody() {
            return new String(body, java.nio.charset.StandardCharsets.UTF_8);
        }

        Map<String, List<String>> lastHeaders() {
            return headers;
        }
    }

    /**
     * The busy helper (WT15-GEN-00082's D-OFT7 rule): pushes, then again under the same caller key
     * while <code>metric_create_busy</code> is above 0, at most 30 pushes 2 s apart; one line to
     * the output when it had to push again.
     */
    static IngestResult busy(String name, Supplier<IngestResult> push) {
        IngestResult last = null;
        for (int n = 1; n <= 30; n++) {
            last = push.get();
            if (last.rejected().getOrDefault("metric_create_busy", 0L) == 0) {
                if (n > 1) {
                    System.err.println(
                            name + ": metric_create_busy on " + (n - 1) + " push(es), sent again");
                }
                return last;
            }
            sleep(2000);
        }
        return fail(
                name + ": metric_create_busy on 30 pushes; the last rejected " + last.rejected());
    }

    /** Tries up to 15 times, 2 s apart, until <code>ok</code> holds; returns the last result. */
    static <T> T until(Supplier<T> attempt, Predicate<T> ok) {
        T last = attempt.get();
        for (int i = 1; i < 15 && !ok.test(last); i++) {
            sleep(2000);
            last = attempt.get();
        }
        return last;
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted");
        }
    }

    // ------------------------------------------------------------------ reflection

    /**
     * Calls <code>client.&lt;accessor&gt;().&lt;method&gt;(ids…, params, null)</code> by
     * reflection; the params are built from the query values (wire name to value).
     */
    static Object call(
            WatchTower15Client client,
            String accessor,
            String method,
            List<String> ids,
            Map<String, Object> query) {
        try {
            Method acc = WatchTower15Client.class.getMethod(snake(accessor));
            Object service = acc.invoke(client);
            Class<?> type = acc.getReturnType();
            Method chosen = null;
            for (Method m : type.getMethods()) {
                if (!m.getName().equals(method)) {
                    continue;
                }
                int n = m.getParameterCount();
                boolean hasParams =
                        n == ids.size() + 2
                                && !m.getParameterTypes()[ids.size()]
                                        .getSimpleName()
                                        .equals("RequestOptions");
                if (hasParams || (chosen == null && n == ids.size() + 1 && query.isEmpty())) {
                    chosen = m;
                    if (hasParams) {
                        break;
                    }
                }
            }
            if (chosen == null) {
                return fail(type.getSimpleName() + " has no method " + method + " for " + ids);
            }
            Object[] args = new Object[chosen.getParameterCount()];
            for (int i = 0; i < ids.size(); i++) {
                args[i] = ids.get(i);
            }
            if (chosen.getParameterCount() == ids.size() + 2) {
                args[ids.size()] = params(chosen.getParameterTypes()[ids.size()], query);
            }
            return chosen.invoke(service, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The accessor names are the generated ones already; kept as a seam for a renamed one. */
    private static String snake(String accessor) {
        return accessor;
    }

    private static Object params(Class<?> type, Map<String, Object> query)
            throws ReflectiveOperationException {
        Object builder = type.getMethod("builder").invoke(null);
        for (Map.Entry<String, Object> e : query.entrySet()) {
            String name = camel(e.getKey());
            Method setter = null;
            for (Method m : builder.getClass().getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 1) {
                    setter = m;
                }
            }
            if (setter == null) {
                fail(type.getSimpleName() + " has no query setter " + name);
                return null;
            }
            setter.invoke(builder, convert(e.getValue(), setter.getParameterTypes()[0]));
        }
        return builder.getClass().getMethod("build").invoke(builder);
    }

    private static Object convert(Object value, Class<?> target)
            throws ReflectiveOperationException {
        if (target == Long.class || target == long.class) {
            return Long.valueOf(((Number) value).longValue());
        }
        if (target == Boolean.class || target == boolean.class) {
            return Boolean.valueOf(String.valueOf(value));
        }
        if (target == String.class) {
            return String.valueOf(value);
        }
        if (target == List.class) {
            return List.of(String.valueOf(value));
        }
        return target.getMethod("of", String.class).invoke(null, String.valueOf(value));
    }

    static String camel(String snake) {
        StringBuilder out = new StringBuilder();
        boolean up = false;
        for (int i = 0; i < snake.length(); i++) {
            char c = snake.charAt(i);
            if (c == '_') {
                up = true;
            } else {
                out.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return out.toString();
    }

    /** The UUID of the first row of an area's list, or null when it is empty. */
    static String firstUuid(WatchTower15Client client, String accessor, Map<String, Object> extra) {
        Map<String, Object> query = new java.util.LinkedHashMap<>(extra);
        Object page = call(client, accessor, "list", List.of(), query);
        List<?> data = ((com.watchtower15.api.Page<?>) page).data();
        return data.isEmpty() ? null : uuidOf(data.get(0));
    }

    static String uuidOf(Object row) {
        try {
            return (String) row.getClass().getMethod("uuid").invoke(row);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(row.getClass() + " has no uuid()", e);
        }
    }

    /** A decoded answer as JSON: a model by its toJson(), a list by its items. */
    static JsonValue json(Object value) {
        if (value instanceof JsonValue v) {
            return v;
        }
        if (value instanceof String s) {
            return JsonValue.of(s);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, JsonValue> members = new java.util.LinkedHashMap<>();
            map.forEach((k, v) -> members.put(String.valueOf(k), json(v)));
            return JsonObject.of(members);
        }
        if (value instanceof List<?> list) {
            List<JsonValue> items = new ArrayList<>();
            for (Object o : list) {
                items.add(json(o));
            }
            return com.watchtower15.JsonArray.of(items);
        }
        try {
            return (JsonObject) value.getClass().getMethod("toJson").invoke(value);
        } catch (ReflectiveOperationException e) {
            return fail("no JSON form for " + value.getClass());
        }
    }

    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
