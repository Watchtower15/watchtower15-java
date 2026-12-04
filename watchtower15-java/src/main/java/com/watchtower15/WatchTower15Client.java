package com.watchtower15;

import com.watchtower15.api.WatchTower15Services;
import com.watchtower15.api.models.MeView;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.JdkHttpTransport;
import com.watchtower15.ingest.IngestServices;
import com.watchtower15.internal.ClientConfig;
import com.watchtower15.internal.Credentials;
import com.watchtower15.internal.Urls;
import com.watchtower15.internal.UserAgent;
import com.watchtower15.internal.WatchTower15ClientImpl;
import com.watchtower15.internal.generated.House;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** The client of the WatchTower15 REST API. */
public interface WatchTower15Client extends WatchTower15Services, AutoCloseable {
    /** A new builder. */
    static Builder builder() {
        return new Builder();
    }

    /** A client configured from the environment: the five <code>WT15_*</code> variables. */
    static WatchTower15Client fromEnv() {
        return builder().fromEnv().build();
    }

    /**
     * A client configured from the map alone, which is how a test or a runner gives its own
     * environment.
     */
    static WatchTower15Client fromEnv(Map<String, String> env) {
        return builder().fromEnv(env).build();
    }

    /** The metric and log publishers: pushes with a source's token. */
    IngestServices ingest();

    /** The calls of the signed-in key's own identity. */
    default MeView me() {
        return me(null);
    }

    /** As above, with the call's own options. */
    MeView me(@Nullable RequestOptions options);

    /** As above, with the status, headers and request id. */
    RawResponse<MeView> meWithRawResponse(@Nullable RequestOptions options);

    /**
     * An operation newer than the installed SDK, through the same authentication, retries and
     * errors: the method (GET, POST, PUT, PATCH or DELETE), a path under the API's base URL whose
     * <code>{placeholders}</code> are filled from the params (a string or an integer each), and the
     * remaining params as the query of a GET or DELETE, else as a JSON body. It answers with the
     * envelope; a 204 answers <code>{"data": null}</code>.
     */
    JsonObject request(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options);

    /** As <code>request</code>, with the status, headers and request id. */
    RawResponse<JsonObject> requestWithRawResponse(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options);

    /** As above, with no params and no options. */
    default JsonObject request(String method, String path) {
        return request(method, path, Map.of(), null);
    }

    /** As above, with no options. */
    default JsonObject request(String method, String path, Map<String, ?> params) {
        return request(method, path, params, null);
    }

    /** The same calls, each answering with a future. */
    WatchTower15ClientAsync async();

    /** Releases what the client holds. */
    @Override
    void close();

    /** Builds a client. */
    final class Builder {
        private @Nullable String apiKey;
        private @Nullable String metricsToken;
        private @Nullable Supplier<String> metricsTokenSupplier;
        private @Nullable String logsToken;
        private @Nullable String apiUrl;
        private @Nullable String ingestUrl;
        private @Nullable Duration timeout;
        private @Nullable Duration connectTimeout;
        private @Nullable Integer maxRetries;
        private @Nullable Duration maxRetryWait;
        private @Nullable String framework;
        private @Nullable String appInfo;
        private @Nullable SdkClock clock;
        private @Nullable HttpTransport transport;

        Builder() {}

        /** The API key. */
        public Builder apiKey(String apiKey) {
            this.apiKey = apiKey;
            return this;
        }

        /** The metric source token. */
        public Builder metricsToken(String metricsToken) {
            this.metricsToken = metricsToken;
            return this;
        }

        /**
         * The metric source token from a supplier: resolved at the first push, kept at most 300
         * seconds, and asked again after a 401 or 403.
         */
        public Builder metricsToken(Supplier<String> supplier) {
            this.metricsTokenSupplier = supplier;
            this.metricsToken = null;
            return this;
        }

        /** The log source token. */
        public Builder logsToken(String logsToken) {
            this.logsToken = logsToken;
            return this;
        }

        /** The REST API's base URL. */
        public Builder apiUrl(String apiUrl) {
            this.apiUrl = apiUrl;
            return this;
        }

        /** The ingest API's base URL. */
        public Builder ingestUrl(String ingestUrl) {
            this.ingestUrl = ingestUrl;
            return this;
        }

        /** The timeout of a whole call: above zero and at most 300 seconds. */
        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        /** The connect timeout: above zero and not above the timeout. */
        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
            return this;
        }

        /** The retries of a call: 0 to 10. */
        public Builder maxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
            return this;
        }

        /** The longest the SDK waits on a <code>Retry-After</code>. */
        public Builder maxRetryWait(Duration maxRetryWait) {
            this.maxRetryWait = maxRetryWait;
            return this;
        }

        /**
         * The application, as <code>name/version</code>, appended to the <code>User-Agent</code>.
         */
        public Builder appInfo(String appInfo) {
            this.appInfo = UserAgent.appInfo(appInfo);
            return this;
        }

        /**
         * The framework the client runs under; the header carries one, and the first named stays.
         */
        public Builder framework(String name, String version) {
            String value = UserAgent.framework(name, version);
            if (this.framework == null) {
                this.framework = value;
            }
            return this;
        }

        /** The clock every wait goes through. */
        public Builder clock(SdkClock clock) {
            this.clock = clock;
            return this;
        }

        /**
         * The transport to send through; it stays its giver's, so the client never closes it and
         * one transport can serve several clients.
         */
        public Builder transport(HttpTransport transport) {
            this.transport = transport;
            return this;
        }

        /** Fills what the builder does not hold yet from the environment. */
        public Builder fromEnv() {
            return fromEnv(System.getenv());
        }

        /** Fills what the builder does not hold yet from the map alone. */
        public Builder fromEnv(Map<String, String> env) {
            if (apiKey == null) {
                apiKey = value(env, "WT15_API_KEY");
            }
            if (metricsToken == null && metricsTokenSupplier == null) {
                metricsToken = value(env, "WT15_METRICS_TOKEN");
            }
            if (logsToken == null) {
                logsToken = value(env, "WT15_LOGS_TOKEN");
            }
            if (apiUrl == null) {
                apiUrl = value(env, "WT15_API_URL");
            }
            if (ingestUrl == null) {
                ingestUrl = value(env, "WT15_INGEST_URL");
            }
            return this;
        }

        private static @Nullable String value(Map<String, String> env, String name) {
            String v = env.get(name);
            return v == null || v.isBlank() ? null : v.strip();
        }

        @Override
        public String toString() {
            return "WatchTower15Client.Builder{apiKey="
                    + masked(apiKey)
                    + ", metricsToken="
                    + (metricsTokenSupplier != null ? "supplier" : masked(metricsToken))
                    + ", logsToken="
                    + masked(logsToken)
                    + ", apiUrl="
                    + apiUrl
                    + ", ingestUrl="
                    + ingestUrl
                    + "}";
        }

        private static String masked(@Nullable String value) {
            return value == null ? "unset" : CredentialFormat.mask(value.strip());
        }

        /** Checks everything and builds the client. */
        public WatchTower15Client build() {
            return new WatchTower15ClientImpl(config());
        }

        private ClientConfig config() {
            Duration t = timeout != null ? timeout : seconds(House.CLIENT_TIMEOUT_S);
            if (t.isZero()
                    || t.isNegative()
                    || t.compareTo(Duration.ofSeconds(House.CLIENT_BOUNDS_TIMEOUT_S_MAX)) > 0) {
                throw new ConfigurationException("timeout must be above 0 and at most 300 seconds");
            }
            Duration c =
                    connectTimeout != null
                            ? connectTimeout
                            : seconds(House.CLIENT_CONNECT_TIMEOUT_S);
            if (connectTimeout != null && (c.isZero() || c.isNegative() || c.compareTo(t) > 0)) {
                throw new ConfigurationException(
                        "connectTimeout must be above 0 and not above timeout");
            }
            if (c.compareTo(t) > 0) {
                c = t;
            }
            int retries = maxRetries != null ? maxRetries : (int) House.CLIENT_MAX_RETRIES;
            if (retries < House.CLIENT_BOUNDS_MAX_RETRIES_MIN
                    || retries > House.CLIENT_BOUNDS_MAX_RETRIES_MAX) {
                throw new ConfigurationException("maxRetries must be between 0 and 10");
            }
            Duration wait =
                    maxRetryWait != null ? maxRetryWait : seconds(House.RETRY_MAX_RETRY_WAIT_S);
            if (wait.isNegative()) {
                throw new ConfigurationException("maxRetryWait must be 0 or more");
            }
            SdkClock clk = clock != null ? clock : SdkClock.system();
            Credentials credentials =
                    metricsTokenSupplier != null
                            ? new Credentials(
                                    check(apiKey, CredentialFormat.Kind.API_KEY),
                                    metricsTokenSupplier,
                                    check(logsToken, CredentialFormat.Kind.LOGS_TOKEN),
                                    clk)
                            : new Credentials(
                                    check(apiKey, CredentialFormat.Kind.API_KEY),
                                    check(metricsToken, CredentialFormat.Kind.METRICS_TOKEN),
                                    check(logsToken, CredentialFormat.Kind.LOGS_TOKEN));
            String api = Urls.base(apiUrl != null ? apiUrl : House.CLIENT_API_URL, "apiUrl");
            String ingest =
                    Urls.base(ingestUrl != null ? ingestUrl : House.CLIENT_INGEST_URL, "ingestUrl");
            return new ClientConfig(
                    credentials,
                    api,
                    ingest,
                    t,
                    c,
                    retries,
                    wait,
                    UserAgent.build(framework, appInfo),
                    clk,
                    transport != null ? transport : new JdkHttpTransport());
        }

        private static Duration seconds(double s) {
            return Duration.ofMillis(Math.round(s * 1000));
        }

        private static @Nullable String check(
                @Nullable String value, CredentialFormat.Kind expected) {
            if (value == null) {
                return null;
            }
            String v = value.strip();
            boolean ok =
                    switch (expected) {
                        case API_KEY -> CredentialFormat.isApiKey(v);
                        case METRICS_TOKEN -> CredentialFormat.isMetricsToken(v);
                        case LOGS_TOKEN -> CredentialFormat.isLogsToken(v);
                    };
            if (ok) {
                return v;
            }
            java.util.Optional<CredentialFormat.Kind> actual = CredentialFormat.kindOf(v);
            if (actual.isPresent() && actual.get() != expected) {
                throw new ConfigurationException(
                        expected.option()
                                + " was given "
                                + CredentialFormat.describe(v)
                                + ", which belongs in "
                                + actual.get().option()
                                + " ("
                                + actual.get().variable()
                                + ")");
            }
            throw new ConfigurationException(
                    expected.option()
                            + " is not a valid "
                            + expected.noun2()
                            + ": "
                            + CredentialFormat.mask(v));
        }
    }
}
