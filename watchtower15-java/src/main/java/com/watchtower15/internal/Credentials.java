package com.watchtower15.internal;

import com.watchtower15.CredentialFormat;
import com.watchtower15.errors.ConfigurationException;
import org.jspecify.annotations.Nullable;

/**
 * The credentials of one client: never in a public accessor, never in a message, masked in
 * toString, not Serializable.
 */
public final class Credentials {
    private final @Nullable String apiKey;
    private final @Nullable String metricsToken;
    private final @Nullable String logsToken;

    /** Holds the credentials, each already checked. */
    public Credentials(
            @Nullable String apiKey, @Nullable String metricsToken, @Nullable String logsToken) {
        this.apiKey = apiKey;
        this.metricsToken = metricsToken;
        this.logsToken = logsToken;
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
        return require(metricsToken, CredentialFormat.Kind.METRICS_TOKEN);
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
                            + " is set: pass it to the builder's "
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
