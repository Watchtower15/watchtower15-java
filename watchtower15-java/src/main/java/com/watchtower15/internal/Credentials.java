package com.watchtower15.internal;

import com.watchtower15.CredentialFormat;
import com.watchtower15.SdkClock;
import com.watchtower15.errors.ConfigurationException;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The credentials of one client: never in a public accessor, never in a message, masked in
 * toString, not Serializable.
 */
public final class Credentials {
    private static final long SUPPLIED_KEPT_S = 300;

    private final @Nullable String apiKey;
    private final @Nullable String metricsToken;
    private final @Nullable String logsToken;
    private final @Nullable Supplier<String> metricsSupplier;
    private final @Nullable SdkClock clock;
    private @Nullable String suppliedToken;
    private @Nullable Instant suppliedAt;

    /** Holds the credentials, each already checked. */
    public Credentials(
            @Nullable String apiKey, @Nullable String metricsToken, @Nullable String logsToken) {
        this.apiKey = apiKey;
        this.metricsToken = metricsToken;
        this.logsToken = logsToken;
        this.metricsSupplier = null;
        this.clock = null;
    }

    /**
     * Holds credentials whose metric token comes from a supplier: resolved lazily, kept at most 300
     * seconds on the clock, and forgotten when a request with it is refused.
     */
    public Credentials(
            @Nullable String apiKey,
            Supplier<String> metricsSupplier,
            @Nullable String logsToken,
            SdkClock clock) {
        this.apiKey = apiKey;
        this.metricsToken = null;
        this.logsToken = logsToken;
        this.metricsSupplier = metricsSupplier;
        this.clock = clock;
    }

    /**
     * The API key; a missing one is a ConfigurationException naming the option and the variable.
     */
    public String requireApiKey() {
        return require(apiKey, CredentialFormat.Kind.API_KEY);
    }

    /**
     * The metric source token; a missing one is a ConfigurationException naming the option and the
     * variable.
     */
    public String requireMetricsToken() {
        if (metricsSupplier != null && clock != null) {
            return supplied(metricsSupplier, clock);
        }
        return require(metricsToken, CredentialFormat.Kind.METRICS_TOKEN);
    }

    private synchronized String supplied(Supplier<String> supplier, SdkClock sdkClock) {
        Instant now = sdkClock.now();
        String cached = suppliedToken;
        Instant at = suppliedAt;
        if (cached != null
                && at != null
                && Duration.between(at, now).compareTo(Duration.ofSeconds(SUPPLIED_KEPT_S)) < 0) {
            return cached;
        }
        String value;
        try {
            value = supplier.get();
        } catch (ConfigurationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ConfigurationException(
                    "the metricsToken supplier threw " + e.getClass().getSimpleName());
        }
        if (value == null || value.isBlank()) {
            throw new ConfigurationException("the metricsToken supplier returned no token");
        }
        String token = value.strip();
        if (!CredentialFormat.isMetricsToken(token)) {
            throw new ConfigurationException(
                    "the metricsToken supplier returned a value that is not a valid metric source token: "
                            + CredentialFormat.mask(token));
        }
        suppliedToken = token;
        suppliedAt = now;
        return token;
    }

    /** Forgets a supplied metric token, so the next request asks the supplier again. */
    public synchronized void forgetMetricsToken() {
        suppliedToken = null;
        suppliedAt = null;
    }

    /**
     * The log source token; a missing one is a ConfigurationException naming the option and the
     * variable.
     */
    public String requireLogsToken() {
        return require(logsToken, CredentialFormat.Kind.LOGS_TOKEN);
    }

    private static String require(@Nullable String value, CredentialFormat.Kind kind) {
        if (value == null) {
            throw new ConfigurationException(
                    "no "
                            + kind.option()
                            + " ("
                            + kind.variable()
                                    .substring("WT15_".length())
                                    .toLowerCase(java.util.Locale.ROOT)
                            + ") is set: pass it to the builder's "
                            + kind.option()
                            + "(…) or set "
                            + kind.variable());
        }
        return value;
    }

    /** Whether an API key is set. */
    public boolean hasApiKey() {
        return apiKey != null;
    }

    @Override
    public String toString() {
        return "Credentials{apiKey="
                + (apiKey == null ? "unset" : CredentialFormat.mask(apiKey))
                + ", metricsToken="
                + (metricsToken == null ? "unset" : CredentialFormat.mask(metricsToken))
                + ", logsToken="
                + (logsToken == null ? "unset" : CredentialFormat.mask(logsToken))
                + "}";
    }
}
